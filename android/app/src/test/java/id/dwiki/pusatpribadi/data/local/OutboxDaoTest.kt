package id.dwiki.pusatpribadi.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class OutboxDaoTest {
    private lateinit var db: AppDatabase
    private lateinit var dao: OutboxDao

    private fun row(key: String, postedAt: Long) =
        RawNotificationEntity(key = key, pkg = "id.dana", title = "t", text = "x", bigText = null, postedAtEpochMs = postedAt, zoneId = "Asia/Jakarta")

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.outboxDao()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun sameNotificationTwiceKeepsOneRow() = runTest {
        dao.insertIgnore(row("k1", 100))
        val second = dao.insertIgnore(row("k1", 100))
        assertEquals(-1L, second)
        assertEquals(1, dao.allForExport().size)
    }

    @Test
    fun repostWithNewPostTimeIsIgnored() = runTest {
        assertTrue(dao.insertCaptured(row("k1", 100_000)) > 0)
        // Same key and text, re-posted 90 s later by Android with a new postTime.
        assertEquals(-1L, dao.insertCaptured(row("k1", 190_000)))
        assertEquals(1, dao.allForExport().size)
    }

    @Test
    fun sameKeyWithNewTextIsKept() = runTest {
        dao.insertCaptured(row("k1", 100_000))
        assertTrue(dao.insertCaptured(row("k1", 160_000).copy(text = "Rp30.000")) > 0)
        assertEquals(2, dao.allForExport().size)
    }

    @Test
    fun sameTextLongAfterIsKept() = runTest {
        dao.insertCaptured(row("k1", 100_000))
        assertTrue(dao.insertCaptured(row("k1", 100_000 + 60 * 60 * 1000L)) > 0)
        assertEquals(2, dao.allForExport().size)
    }

    @Test
    fun pendingIsOldestFirst() = runTest {
        dao.insertIgnore(row("b", 300))
        dao.insertIgnore(row("a", 100))
        dao.insertIgnore(row("c", 200))
        assertEquals(listOf("a", "c", "b"), dao.pending().map { it.key })
    }

    @Test
    fun markSentRemovesFromPending() = runTest {
        dao.insertIgnore(row("a", 100))
        dao.insertIgnore(row("b", 200))
        val first = dao.pending().first()
        dao.markSent(listOf(first.id))
        assertEquals(listOf("b"), dao.pending().map { it.key })
        assertEquals(1, dao.countPending().first())
    }

    @Test
    fun bumpAttemptsIncrements() = runTest {
        dao.insertIgnore(row("a", 100))
        val id = dao.pending().single().id
        dao.bumpAttempts(listOf(id))
        dao.bumpAttempts(listOf(id))
        assertEquals(2, dao.pending().single().attempts)
    }

    @Test
    fun pendingRespectsLimit() = runTest {
        (1..5).forEach { dao.insertIgnore(row("k$it", it.toLong())) }
        assertEquals(3, dao.pending(limit = 3).size)
    }

    @Test
    fun markSentWithTimestampPersistsSentAtEpochMs() = runTest {
        val id = dao.insertIgnore(row("k1", 100L))
        dao.markSent(listOf(id), 1_700_000_000_000L)
        val stored = dao.allForExport().single()
        assertTrue(stored.sent)
        assertEquals(1_700_000_000_000L, stored.sentAtEpochMs)
    }

    @Test
    fun updateUserNoteIfPendingUpdatesUnsentAndSkipsAlreadySent() = runTest {
        val unsentId = dao.insertIgnore(row("unsent", 100L))
        val sentId = dao.insertIgnore(row("sent", 200L))
        dao.markSent(listOf(sentId), 1_000L)

        val updatedUnsent = dao.updateUserNoteIfPending(unsentId, "Beli kopi")
        val updatedSent = dao.updateUserNoteIfPending(sentId, "Terlambat")

        assertEquals(1, updatedUnsent)
        assertEquals(0, updatedSent)
        val rows = dao.allForExport().associateBy { it.id }
        assertEquals("Beli kopi", rows[unsentId]!!.userNote)
        assertEquals(null, rows[sentId]!!.userNote)
    }

    @Test
    fun pruneSentOlderThanDeletesOldSentRowsWhileKeepingRecentAndUnsent() = runTest {
        val dayMs = 24L * 60 * 60 * 1000L
        val now = 100L * dayMs
        val cutoff = now - 30L * dayMs

        dao.insertIgnore(row("oldUnsent", now - 40L * dayMs))
        val oldSentId = dao.insertIgnore(row("oldSent", now - 35L * dayMs))
        val recentSentId = dao.insertIgnore(row("recentSent", now - 10L * dayMs))
        val boundarySentId = dao.insertIgnore(row("boundarySent", now - 30L * dayMs))

        dao.markSent(listOf(oldSentId), now - 31L * dayMs)
        dao.markSent(listOf(recentSentId), now - 10L * dayMs)
        dao.markSent(listOf(boundarySentId), cutoff)

        val deleted = dao.pruneSentOlderThan(cutoff)

        assertEquals(1, deleted)
        assertEquals(
            setOf("oldUnsent", "recentSent", "boundarySent"),
            dao.allForExport().map { it.key }.toSet(),
        )
    }

    @Test
    fun pendingNoteUpsertReplacesNoteForSameNotificationKey() = runTest {
        val notes = db.pendingNoteDao()
        notes.upsert(
            PendingNoteEntity(
                pkg = "id.dana",
                key = "k1",
                postedAtEpochMs = 1_000L,
                zoneId = "Asia/Jakarta",
                userNote = "kopi",
                createdAtEpochMs = 2_000L,
            ),
        )
        notes.upsert(
            PendingNoteEntity(
                pkg = "id.dana",
                key = "k1",
                postedAtEpochMs = 1_000L,
                zoneId = "Asia/Jakarta",
                userNote = "makan siang",
                createdAtEpochMs = 3_000L,
            ),
        )

        val stored = notes.pending()
        assertEquals(1, stored.size)
        assertEquals("makan siang", stored.single().userNote)
        assertEquals(1, notes.countPending().first())
    }

    @Test
    fun pendingNoteOrdersOldestFirstBumpsAttemptsAndDeletesByIds() = runTest {
        val notes = db.pendingNoteDao()
        notes.upsert(PendingNoteEntity(pkg = "id.dana", key = "k2", postedAtEpochMs = 2L, zoneId = "Asia/Jakarta", userNote = "dua", createdAtEpochMs = 300L))
        notes.upsert(PendingNoteEntity(pkg = "id.dana", key = "k1", postedAtEpochMs = 1L, zoneId = "Asia/Jakarta", userNote = "satu", createdAtEpochMs = 100L))
        notes.upsert(PendingNoteEntity(pkg = "id.dana", key = "k3", postedAtEpochMs = 3L, zoneId = "Asia/Jakarta", userNote = "tiga", createdAtEpochMs = 200L))

        val topTwo = notes.pending(limit = 2)
        assertEquals(listOf("k1", "k3"), topTwo.map { it.key })

        notes.bumpAttempts(listOf(topTwo.first().id))
        assertEquals(1, notes.pending().first().attempts)

        notes.deleteByIds(listOf(topTwo.first().id))
        assertEquals(listOf("k3", "k2"), notes.pending().map { it.key })
        assertEquals(2, notes.countPending().first())
    }
}
