package id.dwiki.pusatpribadi.ui

import android.Manifest
import android.app.Application
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.core.app.ActivityOptionsCompat
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.capture.AllowedApps
import id.dwiki.pusatpribadi.data.remote.ApiFactory
import id.dwiki.pusatpribadi.data.settings.FakeSecretStore
import id.dwiki.pusatpribadi.data.settings.SettingsStore
import id.dwiki.pusatpribadi.ui.common.SystemIntents
import id.dwiki.pusatpribadi.ui.onboarding.OnboardingScreen
import id.dwiki.pusatpribadi.ui.settings.PostNotificationSection
import id.dwiki.pusatpribadi.ui.settings.SettingsScreen
import id.dwiki.pusatpribadi.ui.settings.SettingsViewModel
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class HardeningUiTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var app: Application
    private lateinit var scope: CoroutineScope
    private lateinit var settings: SettingsStore
    private lateinit var secrets: FakeSecretStore
    private lateinit var viewModelStore: ViewModelStore
    private var vmCounter = 0

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        app = ApplicationProvider.getApplicationContext()
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        settings = SettingsStore(PreferenceDataStoreFactory.create(scope = scope) { tmp.newFile("ui.preferences_pb") })
        secrets = FakeSecretStore()
        viewModelStore = ViewModelStore()
        vmCounter = 0
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        runBlocking { scope.coroutineContext[Job]!!.cancelAndJoin() }
        Dispatchers.resetMain()
    }

    private fun vm(
        listenerGranted: Boolean = false,
        postNotifGranted: Boolean = false,
        batteryUnrestricted: Boolean = false,
    ): SettingsViewModel = ViewModelProvider(
        viewModelStore,
        viewModelFactory {
            initializer {
                SettingsViewModel(
                    settings = settings,
                    secrets = secrets,
                    pendingCount = flowOf(0),
                    listenerGranted = { listenerGranted },
                    apiFactory = { url, token -> ApiFactory.create(url, token) },
                    postNotifGranted = { postNotifGranted },
                    batteryUnrestricted = { batteryUnrestricted },
                )
            }
        },
    )["vm-${vmCounter++}", SettingsViewModel::class.java]

    @Test
    fun openAppInfoLaunchesApplicationDetailsForPackage() {
        SystemIntents.openAppInfo(app)
        val launched: Intent? = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull(launched)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, launched!!.action)
        assertEquals("package:${app.packageName}", launched.dataString)
    }

    @Test
    fun openNotificationSettingsLaunchesAppNotificationSettings() {
        SystemIntents.openNotificationSettings(app)
        val launched: Intent? = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull(launched)
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, launched!!.action)
        assertEquals(app.packageName, launched.getStringExtra(Settings.EXTRA_APP_PACKAGE))
    }

    @Test
    fun postNotificationSectionOpensNotificationSettingsWhenPermanentlyDenied() {
        Shadows.shadowOf(app.packageManager)
            .setShouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS, false)
        var refreshed = 0
        val owner = deniedRegistryOwner()

        compose.setContent {
            PusatTheme {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                    Column {
                        PostNotificationSection(granted = false, onRefresh = { refreshed++ })
                    }
                }
            }
        }

        compose.onNodeWithText("Izinkan notifikasi Teras").performClick()

        assertEquals(1, refreshed)
        val launched: Intent? = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull(launched)
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, launched!!.action)
        assertEquals(app.packageName, launched.getStringExtra(Settings.EXTRA_APP_PACKAGE))
    }

    @Test
    fun postNotificationSectionDoesNotOpenSettingsWhenRationaleIsShown() {
        Shadows.shadowOf(app.packageManager)
            .setShouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS, true)
        var refreshed = 0
        val owner = deniedRegistryOwner()

        compose.setContent {
            PusatTheme {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                    Column {
                        PostNotificationSection(granted = false, onRefresh = { refreshed++ })
                    }
                }
            }
        }

        compose.onNodeWithText("Izinkan notifikasi Teras").performClick()

        assertEquals(1, refreshed)
        assertNull(Shadows.shadowOf(app).nextStartedActivity)
    }

    private fun deniedRegistryOwner(): ActivityResultRegistryOwner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) {
                dispatchResult(requestCode, false)
            }
        }
    }

    @Test
    fun onboardingStep1AndStep2ShowTerasCopyRestrictedSettingsAndHardeningControls() {
        val model = vm(listenerGranted = true, postNotifGranted = false, batteryUnrestricted = false)
        compose.setContent {
            PusatTheme { OnboardingScreen(model) }
        }

        // Step 0 welcome choice shows both Standalone and Self-Hosted options
        compose.onNodeWithText("teras", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Mulai Tanpa Server").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Atur Server Pribadi").performScrollTo().performClick()

        // Selecting server mode jumps to step 2 when listenerGranted = true; check step 2 controls
        compose.onNodeWithText("Izinkan notifikasi Teras").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Buka pengaturan baterai").performScrollTo().assertIsDisplayed()

        // Go back to step 1 and verify Teras + 13 apps + restricted settings button
        compose.onNodeWithText("Kembali").performScrollTo().performClick()
        AllowedApps.labels.values.forEach { label ->
            compose.onNodeWithText(label, substring = true).assertExists()
        }
        compose.onNodeWithText("Buka Info Aplikasi (izin terbatas)").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Buka pengaturan notifikasi").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun settingsScreenShowsRestrictedSettingsPostNotifAndBatteryStatus() {
        val model = vm(listenerGranted = true, postNotifGranted = false, batteryUnrestricted = true)
        compose.setContent {
            PusatTheme { SettingsScreen(model) }
        }

        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasText("Buka Info Aplikasi (izin terbatas)"))
        compose.onNodeWithText("Buka Info Aplikasi (izin terbatas)").assertIsDisplayed()

        list.performScrollToNode(hasText("Izinkan notifikasi Teras"))
        compose.onNodeWithText("Izinkan notifikasi Teras").assertIsDisplayed()

        list.performScrollToNode(hasText("Tidak dibatasi (Unrestricted)"))
        compose.onNodeWithText("Tidak dibatasi (Unrestricted)").assertIsDisplayed()
    }
}
