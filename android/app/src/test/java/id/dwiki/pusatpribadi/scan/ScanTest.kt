package id.dwiki.pusatpribadi.scan

import android.net.Uri
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.data.local.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ScanTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun defaultNameUsesJakartaTimeAndShortMonth() {
        val t = ZonedDateTime.ofInstant(Instant.parse("2026-12-12T07:05:00Z"), ZoneId.of("UTC"))
        assertEquals("Scan 12 Des 14.05", defaultScanName(t))
    }

    @Test
    fun foldersHaveFixedIdsAndLabels() {
        assertEquals(listOf("tugas" to "Tugas", "berkas" to "Berkas", "pribadi" to "Pribadi", "lainnya" to "Lainnya"),
            ScanFolder.entries.map { it.id to it.label })
    }

    @Test
    fun saveCopiesFilesAndQueues() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        val src = File.createTempFile("scanin", ".pdf").apply { writeBytes("%PDF-1.4 x".toByteArray()) }
        var synced = 0
        val repo = ScanRepository(ctx, db.pendingScanDao(), enqueueSync = { synced++ }, now = { 1_000L })
        val row = repo.save(Uri.fromFile(src), null, 3, ScanFolder.Tugas, "  Tugas Basis Data  ")
        assertEquals("tugas", row.folder)
        assertEquals("Tugas Basis Data", row.title)
        assertEquals(3, row.pages)
        assertTrue(File(row.pdfPath).readText().startsWith("%PDF"))
        assertEquals(listOf(row.clientId), db.pendingScanDao().pending().map { it.clientId })
        assertEquals(1, synced)
        db.close()
    }

    @Test
    fun saveFormDefaultsAndReturnsChoice() {
        var saved: Pair<ScanFolder, String>? = null
        rule.setContent { SaveScanForm("Scan 12 Des 14.05", pages = 2, onSave = { f, t -> saved = f to t }, onCancel = {}) }
        rule.onNodeWithText("Scan 12 Des 14.05").assertExists()
        rule.onNodeWithText("2 halaman", substring = true).assertExists()
        rule.onNodeWithText("Berkas").performClick()
        rule.onNodeWithTag("scan-name").performTextClearance()
        rule.onNodeWithTag("scan-name").performTextInput("KTP")
        rule.onNodeWithText("Simpan").performClick()
        assertEquals(ScanFolder.Berkas to "KTP", saved)
    }

    @Test
    fun blankNameFallsBackToDefault() {
        var saved: Pair<ScanFolder, String>? = null
        rule.setContent { SaveScanForm("Scan 12 Des 14.05", pages = 1, onSave = { f, t -> saved = f to t }, onCancel = {}) }
        rule.onNodeWithTag("scan-name").performTextClearance()
        rule.onNodeWithText("Simpan").performClick()
        assertEquals(ScanFolder.Tugas to "Scan 12 Des 14.05", saved)
    }

    @Test
    fun backgroundSaveReportsFailureInsteadOfCrashing() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        val repo = ScanRepository(ctx, db.pendingScanDao(), enqueueSync = {})
        val done = java.util.concurrent.CountDownLatch(1)
        var result: Result<*>? = null
        repo.saveInBackground(Uri.fromFile(File("/nope/missing.pdf")), null, 1, ScanFolder.Tugas, "x") { result = it; done.countDown() }
        val end = System.currentTimeMillis() + 5_000
        while (!done.await(20, java.util.concurrent.TimeUnit.MILLISECONDS) && System.currentTimeMillis() < end) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        }
        assertTrue(result != null)
        assertTrue(result!!.isFailure)
        db.close()
    }
}
