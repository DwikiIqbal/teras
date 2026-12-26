package id.dwiki.pusatpribadi.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class AppBrandingTest {

    @Test
    fun manifestUsesTerasBrandingLauncherIconAndPostNotifications() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val pm = ctx.packageManager
        val info = ctx.applicationInfo

        assertEquals("Teras", info.loadLabel(pm).toString())
        assertNotEquals(0, info.icon)
        assertNotNull(ContextCompat.getDrawable(ctx, R.drawable.ic_teras_notif))
        assertNotNull(ContextCompat.getDrawable(ctx, R.drawable.ic_teras_logo))
        assertNotNull(ContextCompat.getDrawable(ctx, R.drawable.ic_launcher_foreground))

        @Suppress("DEPRECATION")
        val pkgInfo = pm.getPackageInfo(ctx.packageName, PackageManager.GET_PERMISSIONS)
        assertTrue(
            pkgInfo.requestedPermissions?.contains(Manifest.permission.POST_NOTIFICATIONS) == true,
        )
    }
}
