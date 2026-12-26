package id.dwiki.pusatpribadi.capture

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import id.dwiki.pusatpribadi.MainActivity
import id.dwiki.pusatpribadi.PusatApp
import id.dwiki.pusatpribadi.R
import id.dwiki.pusatpribadi.data.local.AppDatabase
import id.dwiki.pusatpribadi.data.local.RawNotificationEntity
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class DirectReplyReceiverTest {
    private lateinit var app: PusatApp
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.deleteDatabase("pusat.db")
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            app,
            Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
        )
    }

    @After
    fun tearDown() {
        runBlocking {
            app.container.appScope.coroutineContext[Job]?.children?.toList()?.forEach { it.join() }
        }
        db.close()
        app.container.database.close()
        app.deleteDatabase("pusat.db")
    }

    private fun sampleRow(key: String = "k1", sent: Boolean = false) = RawNotificationEntity(
        key = key,
        pkg = "id.dana",
        title = "Pembayaran Berhasil",
        text = "Kamu bayar Rp25.000 ke WARUNG BU SRI",
        bigText = null,
        postedAtEpochMs = 1_700_000_000_000L,
        zoneId = "Asia/Jakarta",
        sent = sent,
        sentAtEpochMs = if (sent) 1_700_000_010_000L else null,
    )

    private fun buildReplyIntent(
        outboxId: Long?,
        pkg: String,
        key: String,
        postedAtEpochMs: Long,
        zoneId: String,
        summary: String,
        replyText: String,
    ): Intent {
        val intent = Intent(app, DirectReplyReceiver::class.java)
        QuickNoteTarget(
            outboxId = outboxId,
            pkg = pkg,
            key = key,
            postedAtEpochMs = postedAtEpochMs,
            zoneId = zoneId,
            summary = summary,
        ).writeTo(intent)
        val remoteInput = RemoteInput.Builder("reply_note").build()
        val bundle = Bundle().apply { putCharSequence("reply_note", replyText) }
        RemoteInput.addResultsToIntent(arrayOf(remoteInput), intent, bundle)
        return intent
    }

    private fun awaitAppScope() {
        runBlocking {
            app.container.appScope.coroutineContext.job.children.toList().forEach { it.join() }
        }
    }

    @Test
    fun noteRepositoryUpdatesUnsentOutboxRowDirectlyAndEnqueuesSync() = runTest {
        val id = db.outboxDao().insertIgnore(sampleRow(sent = false))
        var enqueued = 0
        val repo = NoteRepository(db.outboxDao(), db.pendingNoteDao()) { enqueued++ }

        val saved = repo.saveNote(
            outboxId = id,
            pkg = "id.dana",
            key = "k1",
            postedAtEpochMs = 1_700_000_000_000L,
            zoneId = "Asia/Jakarta",
            rawNote = "  Beli makan siang  ",
        )

        assertTrue(saved)
        assertEquals(1, enqueued)
        assertEquals("Beli makan siang", db.outboxDao().allForExport().single().userNote)
        assertTrue(db.pendingNoteDao().pending().isEmpty())
    }

    @Test
    fun noteRepositoryWritesPendingNoteWhenOutboxRowAlreadySent() = runTest {
        val id = db.outboxDao().insertIgnore(sampleRow(sent = true))
        var enqueued = 0
        val repo = NoteRepository(db.outboxDao(), db.pendingNoteDao()) { enqueued++ }

        val saved = repo.saveNote(
            outboxId = id,
            pkg = "id.dana",
            key = "k1",
            postedAtEpochMs = 1_700_000_000_000L,
            zoneId = "Asia/Jakarta",
            rawNote = "Beli makan siang",
        )

        assertTrue(saved)
        assertEquals(1, enqueued)
        assertNull(db.outboxDao().allForExport().single().userNote)
        val pending = db.pendingNoteDao().pending()
        assertEquals(1, pending.size)
        assertEquals("Beli makan siang", pending.single().userNote)
        assertEquals("id.dana", pending.single().pkg)
        assertEquals("k1", pending.single().key)
    }

    @Test
    fun noteRepositoryIgnoresBlankNote() = runTest {
        val id = db.outboxDao().insertIgnore(sampleRow(sent = false))
        var enqueued = 0
        val repo = NoteRepository(db.outboxDao(), db.pendingNoteDao()) { enqueued++ }

        val saved = repo.saveNote(
            outboxId = id,
            pkg = "id.dana",
            key = "k1",
            postedAtEpochMs = 1_700_000_000_000L,
            zoneId = "Asia/Jakarta",
            rawNote = "   ",
        )

        assertFalse(saved)
        assertEquals(0, enqueued)
        assertNull(db.outboxDao().allForExport().single().userNote)
        assertTrue(db.pendingNoteDao().pending().isEmpty())
    }

    @Test
    fun broadcastWithRemoteInputUpdatesUnsentOutboxRowAndEnqueuesSync() = runBlocking {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val dao = app.container.database.outboxDao()
        val id = dao.insertIgnore(sampleRow(key = "k-broadcast-unsent", sent = false))
        val notifId = DirectReplyNotifier.notificationId("id.dana", "k-broadcast-unsent", 1_700_000_000_000L)

        val intent = buildReplyIntent(
            outboxId = id,
            pkg = "id.dana",
            key = "k-broadcast-unsent",
            postedAtEpochMs = 1_700_000_000_000L,
            zoneId = "Asia/Jakarta",
            summary = "DANA · Pembayaran Rp25.000",
            replyText = "Beli makan siang",
        )
        app.sendBroadcast(intent)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        awaitAppScope()

        assertEquals("Beli makan siang", dao.allForExport().single().userNote)
        assertTrue(app.container.database.pendingNoteDao().pending().isEmpty())
        val work = WorkManager.getInstance(app).getWorkInfosForUniqueWork("sync-now").get()
        assertEquals(1, work.size)
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val confirmed = Shadows.shadowOf(nm).getNotification(notifId)
        assertNotNull(confirmed)
        assertEquals("Catatan disimpan", NotificationCompat.getContentText(confirmed!!))
    }

    @Test
    fun broadcastForAlreadySentOutboxRowWritesPendingNoteAndEnqueuesSync() = runBlocking {
        val dao = app.container.database.outboxDao()
        val id = dao.insertIgnore(sampleRow(key = "k-broadcast-sent", sent = true))

        val intent = buildReplyIntent(
            outboxId = id,
            pkg = "id.dana",
            key = "k-broadcast-sent",
            postedAtEpochMs = 1_700_000_000_000L,
            zoneId = "Asia/Jakarta",
            summary = "DANA · Pembayaran Rp25.000",
            replyText = "Beli makan siang",
        )
        app.sendBroadcast(intent)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        awaitAppScope()

        assertNull(dao.allForExport().single().userNote)
        val pending = app.container.database.pendingNoteDao().pending()
        assertEquals(1, pending.size)
        assertEquals("Beli makan siang", pending.single().userNote)
        assertEquals("k-broadcast-sent", pending.single().key)
        val work = WorkManager.getInstance(app).getWorkInfosForUniqueWork("sync-now").get()
        assertEquals(1, work.size)
    }

    @Test
    fun broadcastWithWhitespaceReplyWritesNothingAndEnqueuesNoSync() = runBlocking {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val dao = app.container.database.outboxDao()
        val id = dao.insertIgnore(sampleRow(key = "k-broadcast-blank", sent = false))
        val captured = CapturedNotification(
            key = "k-broadcast-blank",
            pkg = "id.dana",
            title = "Pembayaran Berhasil",
            text = "Kamu bayar Rp25.000 ke WARUNG BU SRI",
            bigText = null,
            postedAtEpochMs = 1_700_000_000_000L,
            zoneId = "Asia/Jakarta",
        )
        app.container.directReplyNotifier.prompt(id, captured)
        val notifId = DirectReplyNotifier.notificationId("id.dana", "k-broadcast-blank", 1_700_000_000_000L)
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertNotNull(Shadows.shadowOf(nm).getNotification(notifId))

        val intent = buildReplyIntent(
            outboxId = id,
            pkg = "id.dana",
            key = "k-broadcast-blank",
            postedAtEpochMs = 1_700_000_000_000L,
            zoneId = "Asia/Jakarta",
            summary = "DANA · Pembayaran Rp25.000",
            replyText = "   ",
        )
        app.sendBroadcast(intent)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        awaitAppScope()

        assertNull(dao.allForExport().single().userNote)
        assertTrue(app.container.database.pendingNoteDao().pending().isEmpty())
        val work = WorkManager.getInstance(app).getWorkInfosForUniqueWork("sync-now").get()
        assertTrue(work.isEmpty())
        assertNull(Shadows.shadowOf(nm).getNotification(notifId))
    }

    @Test
    fun broadcastWithTargetAndNullRemoteInputCancelsNotification() = runBlocking {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val dao = app.container.database.outboxDao()
        val id = dao.insertIgnore(sampleRow(key = "k-broadcast-null", sent = false))
        val captured = CapturedNotification(
            key = "k-broadcast-null",
            pkg = "id.dana",
            title = "Pembayaran Berhasil",
            text = "Kamu bayar Rp25.000 ke WARUNG BU SRI",
            bigText = null,
            postedAtEpochMs = 1_700_000_000_000L,
            zoneId = "Asia/Jakarta",
        )
        app.container.directReplyNotifier.prompt(id, captured)
        val notifId = DirectReplyNotifier.notificationId("id.dana", "k-broadcast-null", 1_700_000_000_000L)
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertNotNull(Shadows.shadowOf(nm).getNotification(notifId))

        val intent = Intent(app, DirectReplyReceiver::class.java).apply {
            QuickNoteTarget(
                outboxId = id,
                pkg = "id.dana",
                key = "k-broadcast-null",
                postedAtEpochMs = 1_700_000_000_000L,
                zoneId = "Asia/Jakarta",
                summary = "DANA · Pembayaran Rp25.000",
            ).writeTo(this)
        }
        app.sendBroadcast(intent)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        awaitAppScope()

        assertNull(dao.allForExport().single().userNote)
        assertTrue(app.container.database.pendingNoteDao().pending().isEmpty())
        assertTrue(WorkManager.getInstance(app).getWorkInfosForUniqueWork("sync-now").get().isEmpty())
        assertNull(Shadows.shadowOf(nm).getNotification(notifId))
    }

    @Test
    fun notifierPostsHeadsUpWithRemoteInputTapIntentAndDeterministicIdWhenPermitted() {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val notifier = DirectReplyNotifier(app)
        val captured = CapturedNotification(
            key = "k-notif",
            pkg = "id.dana",
            title = "Pembayaran Berhasil",
            text = "Kamu bayar Rp25.000 ke WARUNG BU SRI",
            bigText = null,
            postedAtEpochMs = 1_700_000_000_000L,
            zoneId = "Asia/Jakarta",
        )

        val posted = notifier.prompt(outboxId = 42L, captured = captured)
        assertTrue(posted)

        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = nm.getNotificationChannel("tx_note_prompt")
        assertNotNull(channel)
        assertEquals("Transaksi Baru", channel.name.toString())
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)

        val expectedId = DirectReplyNotifier.notificationId("id.dana", "k-notif", 1_700_000_000_000L)
        assertEquals(expectedId, DirectReplyNotifier.notificationId("id.dana", "k-notif", 1_700_000_000_000L))
        assertNotEquals(expectedId, DirectReplyNotifier.notificationId("id.dana", "k-other", 1_700_000_000_000L))

        val notification: Notification? = Shadows.shadowOf(nm).getNotification(expectedId)
        assertNotNull(notification)
        assertEquals(R.drawable.ic_teras_notif, notification!!.smallIcon.resId)
        assertEquals("DANA · Pembayaran Rp25.000", NotificationCompat.getContentTitle(notification))

        val tapShadow = Shadows.shadowOf(notification.contentIntent)
        assertEquals(MainActivity::class.java.name, tapShadow.savedIntent.component?.className)
        assertTrue((tapShadow.flags and PendingIntent.FLAG_IMMUTABLE) != 0)
        val target = QuickNoteTarget.fromIntent(tapShadow.savedIntent)
        assertEquals(
            QuickNoteTarget(
                outboxId = 42L,
                pkg = "id.dana",
                key = "k-notif",
                postedAtEpochMs = 1_700_000_000_000L,
                zoneId = "Asia/Jakarta",
                summary = "DANA · Pembayaran Rp25.000",
                detail = "Kamu bayar Rp25.000 ke WARUNG BU SRI",
            ),
            target,
        )

        // The note is typed in the pick sheet behind each kind button (see QuickPickTest).
        val action = NotificationCompat.getAction(notification, 0)
        assertNotNull(action)
        assertEquals("Pengeluaran", action!!.title.toString())
        assertTrue((Shadows.shadowOf(action.actionIntent).flags and PendingIntent.FLAG_IMMUTABLE) != 0)
    }

    @Test
    fun notifierSkipsSafelyWhenPostNotificationsDenied() {
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val notifier = DirectReplyNotifier(app)
        val captured = CapturedNotification(
            key = "k-denied",
            pkg = "id.dana",
            title = "Pembayaran Berhasil",
            text = "Kamu bayar Rp25.000 ke WARUNG BU SRI",
            bigText = null,
            postedAtEpochMs = 1_700_000_000_000L,
            zoneId = "Asia/Jakarta",
        )

        val posted = notifier.prompt(outboxId = 7L, captured = captured)
        assertFalse(posted)
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertTrue(Shadows.shadowOf(nm).allNotifications.isEmpty())
    }

    @Test
    fun manifestRegistersNonExportedDirectReplyReceiverAndSingleTopMainActivity() {
        val pm = app.packageManager
        val receiverInfo = pm.getReceiverInfo(ComponentName(app, DirectReplyReceiver::class.java), 0)
        assertFalse(receiverInfo.exported)
        val activityInfo = pm.getActivityInfo(ComponentName(app, MainActivity::class.java), 0)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TOP, activityInfo.launchMode)
    }

    @Test
    fun notifierUsesBigTextFallbackForSummaryAmountAndDetailInTarget() {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val notifier = DirectReplyNotifier(app)
        val captured = CapturedNotification(
            key = "k-bigtext",
            pkg = "id.co.bri.brimo",
            title = "Transaksi",
            text = "Ketuk untuk melihat detail",
            bigText = "Pembayaran QRIS IDR 45.000 di KEDAI KOPI.",
            postedAtEpochMs = 1_700_000_000_000L,
            zoneId = "Asia/Jakarta",
        )

        assertTrue(notifier.prompt(outboxId = 99L, captured = captured))

        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notifId = DirectReplyNotifier.notificationId("id.co.bri.brimo", "k-bigtext", 1_700_000_000_000L)
        val notification = Shadows.shadowOf(nm).getNotification(notifId)!!
        assertEquals("BRImo · Transaksi IDR 45.000", NotificationCompat.getContentTitle(notification))
        assertEquals("Pembayaran QRIS IDR 45.000 di KEDAI KOPI.", NotificationCompat.getContentText(notification))

        val tapIntent = Shadows.shadowOf(notification.contentIntent).savedIntent
        assertEquals(DirectReplyNotifier.ACTION_QUICK_NOTE, tapIntent.action)
        val target = QuickNoteTarget.fromIntent(tapIntent)!!
        assertEquals("BRImo · Transaksi IDR 45.000", target.summary)
        assertEquals("Pembayaran QRIS IDR 45.000 di KEDAI KOPI.", target.detail)
    }
}
