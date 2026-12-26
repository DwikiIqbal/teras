package id.dwiki.pusatpribadi.capture

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.data.local.AppDatabase
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class CaptureHandlerTest {
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    private val captured = CapturedNotification("k1", "id.dana", "Pembayaran Berhasil", "Rp25.000", null, 1000L, "Asia/Jakarta")

    @Test
    fun notificationIsStoredEvenWhenLastSeenWriteFails() = runTest {
        var enqueued = 0
        val handler = CaptureHandler(
            dao = db.outboxDao(),
            markSeen = { _, _ -> throw IOException("datastore broken") },
            enqueueSync = { enqueued++ },
        )
        handler.handle("id.dana", captured, now = 5000L)
        assertEquals(1, db.outboxDao().pending().size)
        assertEquals(1, enqueued)
    }

    @Test
    fun otpNotificationIsNeverStoredOrSynced() = runTest {
        var enqueued = 0
        val seen = mutableListOf<String>()
        val handler = CaptureHandler(db.outboxDao(), { pkg, _ -> seen += pkg }, { enqueued++ })
        val otp = CapturedNotification("k9", "id.dana", "DANA", "Kode OTP kamu 482913. Jangan berikan ke siapa pun.", null, 1000L, "Asia/Jakarta")
        handler.handle("id.dana", otp, 5000L)
        assertEquals(0, db.outboxDao().pending().size)
        assertEquals(0, enqueued)
        assertEquals(listOf("id.dana"), seen)
    }

    @Test
    fun duplicateDoesNotEnqueueSync() = runTest {
        var enqueued = 0
        val seen = mutableListOf<String>()
        val handler = CaptureHandler(db.outboxDao(), { pkg, _ -> seen += pkg }, { enqueued++ })
        handler.handle("id.dana", captured, 5000L)
        handler.handle("id.dana", captured, 6000L)
        assertEquals(1, enqueued)
        assertEquals(listOf("id.dana", "id.dana"), seen)
    }

    @Test
    fun blankNotificationOnlyMarksSeen() = runTest {
        val seen = mutableListOf<String>()
        val handler = CaptureHandler(db.outboxDao(), { pkg, _ -> seen += pkg }, { })
        handler.handle("id.dana", null, 5000L)
        assertEquals(0, db.outboxDao().pending().size)
        assertEquals(listOf("id.dana"), seen)
    }

    @Test
    fun ambiguousDanaTriggersPromptOnceAndDuplicateDoesNotRetrigger() = runTest {
        val ambiguous = CapturedNotification(
            key = "k-dana-qris",
            pkg = "id.dana",
            title = "Pembayaran Berhasil",
            text = "Kamu bayar Rp25.000 ke WARUNG BU SRI",
            bigText = null,
            postedAtEpochMs = 100_000L,
            zoneId = "Asia/Jakarta",
        )
        var enqueued = 0
        val prompts = mutableListOf<Pair<Long, CapturedNotification>>()
        val handler = CaptureHandler(
            dao = db.outboxDao(),
            markSeen = { _, _ -> },
            enqueueSync = { enqueued++ },
            onPromptCandidate = { id, item -> prompts += id to item },
        )

        handler.handle("id.dana", ambiguous, 100_100L)
        handler.handle("id.dana", ambiguous.copy(postedAtEpochMs = 130_000L), 130_100L)

        val stored = db.outboxDao().pending()
        assertEquals(1, stored.size)
        assertEquals(1, enqueued)
        assertEquals(listOf(stored.single().id to ambiguous), prompts)
    }

    @Test
    fun clearBibitReksadanaStoresAndSyncsWithoutTriggeringPrompt() = runTest {
        val bibit = CapturedNotification(
            key = "k-bibit",
            pkg = "com.bibit.bibitid",
            title = "Pembelian Berhasil",
            text = "Pembelian Reksa Dana Sucorinvest Money Market Fund Rp500.000 berhasil",
            bigText = null,
            postedAtEpochMs = 200_000L,
            zoneId = "Asia/Jakarta",
        )
        var enqueued = 0
        val prompts = mutableListOf<Pair<Long, CapturedNotification>>()
        val handler = CaptureHandler(
            dao = db.outboxDao(),
            markSeen = { _, _ -> },
            enqueueSync = { enqueued++ },
            onPromptCandidate = { id, item -> prompts += id to item },
        )

        handler.handle("com.bibit.bibitid", bibit, 200_100L)

        assertEquals(1, db.outboxDao().pending().size)
        assertEquals(1, enqueued)
        assertTrue(prompts.isEmpty())
    }

    @Test
    fun promptFailureStillStoresOutboxRowAndEnqueuesSync() = runTest {
        val ambiguous = CapturedNotification(
            key = "k-dana-err",
            pkg = "id.dana",
            title = "Pembayaran Berhasil",
            text = "Kamu bayar Rp25.000 ke WARUNG BU SRI",
            bigText = null,
            postedAtEpochMs = 300_000L,
            zoneId = "Asia/Jakarta",
        )
        var enqueued = 0
        val seen = mutableListOf<String>()
        val handler = CaptureHandler(
            dao = db.outboxDao(),
            markSeen = { pkg, _ -> seen += pkg },
            enqueueSync = { enqueued++ },
            onPromptCandidate = { _, _ -> throw SecurityException("POST_NOTIFICATIONS denied") },
        )

        handler.handle("id.dana", ambiguous, 300_100L)

        assertEquals(1, db.outboxDao().pending().size)
        assertEquals(1, enqueued)
        assertEquals(listOf("id.dana"), seen)
    }
}
