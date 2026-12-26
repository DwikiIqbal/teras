package id.dwiki.pusatpribadi.capture

import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.PusatApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class CategoryUndoReceiverTest {
    /** No api configured in the test container: the failure branch runs off the main thread and must toast, not crash. */
    @Test
    fun failureShowsToastWithoutCrash() {
        val app: PusatApp = ApplicationProvider.getApplicationContext()
        val intent = Intent(app, CategoryUndoReceiver::class.java).apply {
            putExtra(DirectReplyNotifier.EXTRA_CATEGORY_ID, 7L)
            putExtra(DirectReplyNotifier.EXTRA_NOTIFICATION_ID, -5)
        }
        app.sendBroadcast(intent)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        runBlocking { app.container.appScope.coroutineContext[Job]?.children?.toList()?.forEach { it.join() } }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Gagal membatalkan, coba lagi", ShadowToast.getTextOfLatestToast())
    }
}
