package id.dwiki.pusatpribadi.ui.settings

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.data.settings.SettingsStore
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
class KustomisasiStylesTest {
    @get:Rule val rule = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    @After fun tearDown() = scope.cancel()

    @Test
    fun pickingServerAndQuickCardStylesPersists() {
        val ds = PreferenceDataStoreFactory.create(scope = scope) { tmp.newFile("k.preferences_pb") }
        val store = SettingsStore(ds)
        val server = java.util.concurrent.atomic.AtomicReference("")
        val quick = java.util.concurrent.atomic.AtomicReference("")
        scope.launch { store.serverStyle.collect { server.set(it) } }
        scope.launch { store.quickCardStyle.collect { quick.set(it) } }
        rule.setContent { PusatTheme { KustomisasiScreen(store, onBack = {}) } }

        rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasTestTag("group-Gaya"))
        rule.onNodeWithTag("group-Gaya").performClick()
        rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Gaya halaman Server"))
        rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("C · Rak server"))
        rule.onNodeWithText("C · Rak server").performClick()
        rule.waitUntil(5_000) { server.get() == "C" }

        rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Gaya kartu notifikasi"))
        rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Langsung penuh"))
        rule.onNodeWithText("Langsung penuh").performClick()
        rule.waitUntil(5_000) { quick.get() == "penuh" }
    }
}
