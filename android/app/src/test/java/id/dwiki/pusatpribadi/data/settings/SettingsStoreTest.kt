package id.dwiki.pusatpribadi.data.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import id.dwiki.pusatpribadi.ui.settings.QuickCardStyle
import id.dwiki.pusatpribadi.ui.settings.ServerStyle
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsStoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var store: SettingsStore

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val ds = PreferenceDataStoreFactory.create(scope = scope) { tmp.newFile("s.preferences_pb") }
        store = SettingsStore(ds)
    }

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun serverUrlIsTrimmedAndTrailingSlashStripped() = runTest {
        store.setServerUrl(" https://srv.tail1.ts.net/ ")
        assertEquals("https://srv.tail1.ts.net", store.serverUrl.first())
    }

    @Test
    fun plainHttpIsRejected() = runTest {
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { store.setServerUrl("http://192.0.2.10:8787") }
        }
        assertNull(store.serverUrl.first())
    }

    @Test
    fun lastSeenIsStoredPerPackage() = runTest {
        store.markSeen("id.dana", 1000)
        assertEquals(1000L, store.lastSeen("id.dana").first())
        assertNull(store.lastSeen("id.co.bri.brimo").first())
    }

    @Test
    fun fakeSecretStoreRoundTrips() = runTest {
        val s: SecretStore = FakeSecretStore()
        s.putToken("t0k")
        assertEquals("t0k", s.getToken())
        s.clear()
        assertNull(s.getToken())
    }

    @Test
    fun v2KeysHaveDefaultsAndPersist() = runTest {
        assertEquals("C", store.heroStyle.first())
        assertEquals(false, store.assetCollapsed.first())
        assertEquals(true, store.quickCardEnabled.first())
        store.setHeroStyle("G"); store.setAssetCollapsed(true); store.setQuickCardEnabled(false)
        assertEquals("G", store.heroStyle.first())
        assertEquals(true, store.assetCollapsed.first())
        assertEquals(false, store.quickCardEnabled.first())
    }

    @Test
    fun styleKeysDefaultPersistAndSync() = runTest {
        assertEquals("pil", store.quickCardStyle.first())
        assertEquals("A", store.serverStyle.first())
        store.setQuickCardStyle("penuh"); store.setServerStyle("C")
        val out = store.exportPreferencesPayload()
        assertEquals("penuh", out["quick_card_style"]!!.jsonPrimitive.content)
        assertEquals("C", out["server_style"]!!.jsonPrimitive.content)
        store.applyPreferencesPayload(buildJsonObject { put("quick_card_style", "pil"); put("server_style", "B") })
        assertEquals("pil", store.quickCardStyle.first())
        assertEquals("B", store.serverStyle.first())
    }

    @Test
    fun unknownStyleIdsFallBackToDefaults() {
        assertEquals(QuickCardStyle.Pil, QuickCardStyle.fromId("zzz"))
        assertEquals(QuickCardStyle.Pil, QuickCardStyle.fromId(null))
        assertEquals(ServerStyle.A, ServerStyle.fromId("X"))
        assertEquals(ServerStyle.C, ServerStyle.fromId("C"))
    }

    @Test
    fun themeModeAndPerScreenHeroCollapsePersistIndependently() = runTest {
        assertEquals("system", store.themeMode.first())
        assertEquals(false, store.heroCollapsed("ringkasan").first())
        assertEquals(false, store.heroCollapsed("duit").first())

        store.setThemeMode("dark")
        store.setHeroCollapsed("ringkasan", true)

        assertEquals("dark", store.themeMode.first())
        assertEquals(true, store.heroCollapsed("ringkasan").first())
        assertEquals(false, store.heroCollapsed("duit").first())
    }
}
