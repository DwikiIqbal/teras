package id.dwiki.pusatpribadi.ui.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import id.dwiki.pusatpribadi.capture.AllowedApps
import id.dwiki.pusatpribadi.data.remote.ApiFactory
import id.dwiki.pusatpribadi.data.settings.FakeSecretStore
import id.dwiki.pusatpribadi.data.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var settings: SettingsStore
    private lateinit var secrets: FakeSecretStore
    private lateinit var server: MockWebServer
    private lateinit var viewModelStore: ViewModelStore
    private var vmCounter = 0

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        settings = SettingsStore(PreferenceDataStoreFactory.create(scope = scope) { tmp.newFile("s.preferences_pb") })
        secrets = FakeSecretStore()
        server = MockWebServer().apply { start() }
        viewModelStore = ViewModelStore()
        vmCounter = 0
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        server.shutdown()
        // Let DataStore and the ViewModel's collectors finish on the test Main before restoring it.
        runBlocking { scope.coroutineContext[Job]!!.cancelAndJoin() }
        Dispatchers.resetMain()
    }

    private fun vm(
        listenerGranted: () -> Boolean = { true },
        postNotifGranted: () -> Boolean = { true },
        batteryUnrestricted: () -> Boolean = { false },
    ): SettingsViewModel = ViewModelProvider(
        viewModelStore,
        viewModelFactory {
            initializer {
                SettingsViewModel(
                    settings = settings,
                    secrets = secrets,
                    pendingCount = flowOf(0),
                    listenerGranted = listenerGranted,
                    // The stored URL must be https://; MockWebServer speaks plain http, so route every call to it.
                    apiFactory = { _, token -> ApiFactory.create(server.url("/").toString(), token) },
                    postNotifGranted = postNotifGranted,
                    batteryUnrestricted = batteryUnrestricted,
                )
            }
        },
    )["vm-${vmCounter++}", SettingsViewModel::class.java]

    @Test
    fun saveRejectsPlainHttpAndStoresNothing() = runTest {
        val vm = vm()
        vm.save("http://x", "t")
        assertNotNull(vm.ui.value.error)
        assertNull(settings.serverUrl.first())
        assertNull(secrets.getToken())
    }

    @Test
    fun saveStoresUrlAndToken() = runTest {
        val vm = vm()
        vm.save("https://srv.ts.net", "t")
        assertNull(vm.ui.value.error)
        assertEquals("https://srv.ts.net", settings.serverUrl.first())
        assertEquals("t", secrets.getToken())
        assertTrue(vm.ui.value.hasToken)
    }

    @Test
    fun testConnectionOk() = runTest {
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody("""{"status":"ok","version":"0.1.0"}"""))
        val vm = vm()
        vm.save("https://srv.ts.net", "t")
        vm.testConnection()
        assertEquals(Connection.Ok("0.1.0"), vm.ui.value.connection)
        assertEquals("Bearer t", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun testConnectionWrongToken() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        val vm = vm()
        vm.save("https://srv.ts.net", "salah")
        vm.testConnection()
        assertEquals(Connection.Error("Token salah"), vm.ui.value.connection)
    }

    @Test
    fun testConnectionWithoutSettingsSaysSo() = runTest {
        val vm = vm()
        vm.testConnection()
        assertTrue(vm.ui.value.connection is Connection.Error)
    }

    @Test
    fun refreshListenerStateUpdatesListenerPostNotifAndBatteryFlags() = runTest {
        var listener = false
        var postNotif = false
        var battery = false
        val vm = vm(
            listenerGranted = { listener },
            postNotifGranted = { postNotif },
            batteryUnrestricted = { battery },
        )

        assertFalse(vm.ui.value.listenerGranted)
        assertFalse(vm.ui.value.postNotifGranted)
        assertFalse(vm.ui.value.batteryUnrestricted)

        listener = true
        postNotif = true
        battery = true
        vm.refreshListenerState()

        assertTrue(vm.ui.value.listenerGranted)
        assertTrue(vm.ui.value.postNotifGranted)
        assertTrue(vm.ui.value.batteryUnrestricted)
    }

    @Test
    fun appsListsAll13AllowedApps() = runTest {
        val vm = vm()
        val loaded = vm.ui.first { it.loaded }
        assertEquals(13, loaded.apps.size)
        assertEquals(AllowedApps.packages, loaded.apps.map { it.pkg }.toSet())
    }

    @Test
    fun standaloneModeBypassesOnboardingWithoutServerOrListener() = runTest {
        val vm = vm(listenerGranted = { false })
        val initial = vm.ui.first { it.loaded }
        assertTrue(initial.needsOnboarding)

        vm.enableStandaloneMode()
        assertTrue(vm.ui.value.standaloneMode)
        assertFalse(vm.ui.value.needsOnboarding)

        assertFalse(vm.saveGeminiKey("short"))
        assertTrue(vm.saveGeminiKey("AIzaSyValidTestGeminiKey123456"))
        assertTrue(vm.ui.value.hasGeminiKey)
        assertEquals("AIzaSyValidTestGeminiKey123456", secrets.getGeminiKey())

        vm.clearGeminiKey()
        assertFalse(vm.ui.value.hasGeminiKey)
        assertNull(secrets.getGeminiKey())
    }
}
