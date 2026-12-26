package id.dwiki.pusatpribadi.ui.common

import android.content.Intent
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import id.dwiki.pusatpribadi.MainActivity
import id.dwiki.pusatpribadi.PusatApp
import id.dwiki.pusatpribadi.capture.DirectReplyNotifier
import id.dwiki.pusatpribadi.capture.QuickNoteTarget
import id.dwiki.pusatpribadi.combinedPendingCount
import id.dwiki.pusatpribadi.data.local.PendingNoteEntity
import id.dwiki.pusatpribadi.data.local.RawNotificationEntity
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class MainActivityQuickNoteTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var app: PusatApp

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.deleteDatabase("pusat.db")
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
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        app.container.database.close()
        app.deleteDatabase("pusat.db")
    }

    @Test
    fun mainActivityOpensQuickNoteSheetFromCreateAndNewIntentAndSavesNote() {
        runBlocking {
            val outboxId = app.container.database.outboxDao().insertIgnore(
                RawNotificationEntity(
                    key = "k-act-2",
                    pkg = "id.co.bri.brimo",
                    title = "Transfer Berhasil",
                    text = "Transfer Rp150.000 ke ANDI WIJAYA",
                    bigText = null,
                    postedAtEpochMs = 1_700_000_000_500L,
                    zoneId = "Asia/Jakarta",
                ),
            )

            val firstTarget = QuickNoteTarget(
                outboxId = null,
                pkg = "id.dana",
                key = "k-act-1",
                postedAtEpochMs = 1_700_000_000_000L,
                zoneId = "Asia/Jakarta",
                summary = "DANA · Pembayaran Rp25.000",
            )
            val secondTarget = QuickNoteTarget(
                outboxId = outboxId,
                pkg = "id.co.bri.brimo",
                key = "k-act-2",
                postedAtEpochMs = 1_700_000_000_500L,
                zoneId = "Asia/Jakarta",
                summary = "BRImo · Transfer Rp150.000",
            )

            val launchIntent = Intent(app, MainActivity::class.java).apply {
                action = DirectReplyNotifier.ACTION_QUICK_NOTE
                firstTarget.writeTo(this)
            }
            val controller = Robolectric.buildActivity(MainActivity::class.java, launchIntent).setup()
            compose.waitForIdle()
            compose.onNodeWithText("DANA · Pembayaran Rp25.000").assertIsDisplayed()

            val newIntent = Intent(app, MainActivity::class.java).apply {
                action = DirectReplyNotifier.ACTION_QUICK_NOTE
                secondTarget.writeTo(this)
            }
            controller.newIntent(newIntent)
            compose.waitForIdle()
            compose.onNodeWithText("BRImo · Transfer Rp150.000").assertIsDisplayed()

            // ModalBottomSheet renders inside a Dialog window where Robolectric routes MotionEvents to the main window.
            compose.onNodeWithText("Patungan").performSemanticsAction(SemanticsActions.OnClick)
            compose.onNodeWithText("Simpan catatan").performSemanticsAction(SemanticsActions.OnClick)
            compose.waitUntil(timeoutMillis = 5_000L) {
                compose.onAllNodesWithText("BRImo · Transfer Rp150.000").fetchSemanticsNodes().isEmpty()
            }

            val updated = app.container.database.outboxDao().allForExport().single()
            assertEquals("Patungan", updated.userNote)

            controller.pause().stop().destroy()
        }
    }

    @Test
    fun mainActivityIgnoresHistoryLaunchAndNonQuickNoteActionAndDoesNotReopenAfterDismiss() {
        val target = QuickNoteTarget(
            outboxId = null,
            pkg = "id.dana",
            key = "k-history",
            postedAtEpochMs = 1_700_000_000_000L,
            zoneId = "Asia/Jakarta",
            summary = "DANA · Pembayaran Rp25.000",
        )

        val historyIntent = Intent(app, MainActivity::class.java).apply {
            action = DirectReplyNotifier.ACTION_QUICK_NOTE
            flags = Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY
            target.writeTo(this)
        }
        val historyController = Robolectric.buildActivity(MainActivity::class.java, historyIntent).setup()
        try {
            compose.waitForIdle()
            assertTrue(compose.onAllNodesWithText("DANA · Pembayaran Rp25.000").fetchSemanticsNodes().isEmpty())
        } finally {
            historyController.pause().stop().destroy()
        }

        val wrongActionIntent = Intent(app, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            target.writeTo(this)
        }
        val wrongActionController = Robolectric.buildActivity(MainActivity::class.java, wrongActionIntent).setup()
        try {
            compose.waitForIdle()
            assertTrue(compose.onAllNodesWithText("DANA · Pembayaran Rp25.000").fetchSemanticsNodes().isEmpty())
        } finally {
            wrongActionController.pause().stop().destroy()
        }

        val validTarget = target.copy(detail = "Kamu bayar Rp25.000 ke WARUNG BU SRI")
        val validIntent = Intent(app, MainActivity::class.java).apply {
            action = DirectReplyNotifier.ACTION_QUICK_NOTE
            validTarget.writeTo(this)
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java, validIntent).setup()
        try {
            compose.waitForIdle()
            compose.onNodeWithText("DANA · Pembayaran Rp25.000").assertIsDisplayed()
            compose.onNodeWithText("Kamu bayar Rp25.000 ke WARUNG BU SRI").assertIsDisplayed()

            compose.onNodeWithText("Lewati").performSemanticsAction(SemanticsActions.OnClick)
            compose.waitUntil(timeoutMillis = 5_000L) {
                compose.onAllNodesWithText("DANA · Pembayaran Rp25.000").fetchSemanticsNodes().isEmpty()
            }

            controller.recreate()
            compose.waitForIdle()
            assertTrue(compose.onAllNodesWithText("DANA · Pembayaran Rp25.000").fetchSemanticsNodes().isEmpty())
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun mainActivitySaveQuickNoteCompletesOnAppScopeEvenIfActivityDestroyedImmediately() {
        runBlocking {
            val outboxId = app.container.database.outboxDao().insertIgnore(
                RawNotificationEntity(
                    key = "k-act-destroy",
                    pkg = "id.dana",
                    title = "Pembayaran Berhasil",
                    text = "Kamu bayar Rp25.000 ke WARUNG BU SRI",
                    bigText = null,
                    postedAtEpochMs = 1_700_000_000_500L,
                    zoneId = "Asia/Jakarta",
                ),
            )
            val target = QuickNoteTarget(
                outboxId = outboxId,
                pkg = "id.dana",
                key = "k-act-destroy",
                postedAtEpochMs = 1_700_000_000_500L,
                zoneId = "Asia/Jakarta",
                summary = "DANA · Pembayaran Rp25.000",
            )
            val launchIntent = Intent(app, MainActivity::class.java).apply {
                action = DirectReplyNotifier.ACTION_QUICK_NOTE
                target.writeTo(this)
            }
            val controller = Robolectric.buildActivity(MainActivity::class.java, launchIntent).setup()
            try {
                compose.waitForIdle()
                compose.onNodeWithText("Makan").performSemanticsAction(SemanticsActions.OnClick)
                compose.onNodeWithText("Simpan catatan").performSemanticsAction(SemanticsActions.OnClick)
            } finally {
                controller.pause().stop().destroy()
            }

            app.container.appScope.coroutineContext.job.children.toList().forEach { it.join() }
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val updated = app.container.database.outboxDao().allForExport().single()
            assertEquals("Makan", updated.userNote)
        }
    }

    @Test
    fun mainActivityRotationMidSavePreservesWriteAndClosesRotatedSheet() {
        runBlocking {
            val outboxId = app.container.database.outboxDao().insertIgnore(
                RawNotificationEntity(
                    key = "k-act-rotate",
                    pkg = "id.dana",
                    title = "Pembayaran Berhasil",
                    text = "Kamu bayar Rp25.000 ke WARUNG BU SRI",
                    bigText = null,
                    postedAtEpochMs = 1_700_000_000_600L,
                    zoneId = "Asia/Jakarta",
                ),
            )
            val target = QuickNoteTarget(
                outboxId = outboxId,
                pkg = "id.dana",
                key = "k-act-rotate",
                postedAtEpochMs = 1_700_000_000_600L,
                zoneId = "Asia/Jakarta",
                summary = "DANA · Pembayaran Rp25.000",
                detail = "Kamu bayar Rp25.000 ke WARUNG BU SRI",
            )
            val launchIntent = Intent(app, MainActivity::class.java).apply {
                action = DirectReplyNotifier.ACTION_QUICK_NOTE
                target.writeTo(this)
            }
            val controller = Robolectric.buildActivity(MainActivity::class.java, launchIntent).setup()
            try {
                compose.waitForIdle()
                compose.onNodeWithText("Belanja").performSemanticsAction(SemanticsActions.OnClick)
                compose.onNodeWithText("Simpan catatan").performSemanticsAction(SemanticsActions.OnClick)
                controller.recreate()
                compose.waitUntil(timeoutMillis = 5_000L) {
                    compose.onAllNodesWithText("DANA · Pembayaran Rp25.000").fetchSemanticsNodes().isEmpty()
                }
            } finally {
                controller.pause().stop().destroy()
            }

            val updated = app.container.database.outboxDao().allForExport().single()
            assertEquals("Belanja", updated.userNote)
        }
    }

    @Test
    fun mainActivityCombinedPendingCountIncludesUnsentPendingNotes() {
        runBlocking {
            val db = app.container.database
            assertEquals(0, combinedPendingCount(db).first())

            val outboxId = db.outboxDao().insertIgnore(
                RawNotificationEntity(
                    key = "k-pending-1",
                    pkg = "id.dana",
                    title = "Pembayaran",
                    text = "Rp10.000",
                    bigText = null,
                    postedAtEpochMs = 1_700_000_000_000L,
                    zoneId = "Asia/Jakarta",
                ),
            )
            db.pendingNoteDao().upsert(
                PendingNoteEntity(
                    pkg = "id.dana",
                    key = "k-pending-note",
                    postedAtEpochMs = 1_700_000_000_100L,
                    zoneId = "Asia/Jakarta",
                    userNote = "kopi",
                    createdAtEpochMs = 1_700_000_001_000L,
                ),
            )
            assertEquals(2, combinedPendingCount(db).first())

            db.outboxDao().markSent(listOf(outboxId), 1_700_000_002_000L)
            assertEquals(1, combinedPendingCount(db).first())
        }
    }
}
