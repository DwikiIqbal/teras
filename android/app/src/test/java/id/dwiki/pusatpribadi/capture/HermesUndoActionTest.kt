package id.dwiki.pusatpribadi.capture

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.data.remote.InboxItemDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class HermesUndoActionTest {
    private val app: Context = ApplicationProvider.getApplicationContext()

    private fun actionTitles(item: InboxItemDto): List<String> {
        Shadows.shadowOf(app as android.app.Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(DirectReplyNotifier(app).showHermes(item))
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val n = Shadows.shadowOf(nm).getNotification(DirectReplyNotifier.hermesNotificationId(item.id))
        assertNotNull(n)
        return n!!.actions.orEmpty().map { it.title.toString() }
    }

    @Test
    fun eventWithUndoGetsBatalkanAction() {
        val item = InboxItemDto(id = 5, kind = "hermes", summaryLine = "Kategori baru: Hasil jualan",
            createdAt = "2026-12-20T05:00:00Z", undoCategoryId = 7)
        assertEquals(listOf("Batalkan"), actionTitles(item))
    }

    @Test
    fun eventWithoutUndoHasNoBatalkanAction() {
        val item = InboxItemDto(id = 6, kind = "hermes", summaryLine = "Ringkasan", createdAt = "2026-12-20T05:00:00Z")
        assertTrue(actionTitles(item).isEmpty())
    }
}
