package id.dwiki.pusatpribadi.capture

import android.Manifest
import android.app.Application
import android.content.Context
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class PermissionChecksTest {
    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun isIgnoringBatteryOptimizationsReflectsPowerManagerState() {
        val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        assertFalse(PermissionChecks.isIgnoringBatteryOptimizations(app))

        Shadows.shadowOf(pm).setIgnoringBatteryOptimizations(app.packageName, true)
        assertTrue(PermissionChecks.isIgnoringBatteryOptimizations(app))
    }

    @Test
    fun hasPostNotificationsReflectsRuntimePermissionOnApi33Plus() {
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(PermissionChecks.hasPostNotifications(app))

        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(PermissionChecks.hasPostNotifications(app))
    }

    @Test
    @Config(sdk = [31])
    fun hasPostNotificationsIsAlwaysTrueBelowApi33() {
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(PermissionChecks.hasPostNotifications(app))
    }
}
