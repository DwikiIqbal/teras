package id.dwiki.pusatpribadi.ui.settings

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.data.settings.SettingsStore
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import id.dwiki.pusatpribadi.ui.theme.encodeCustomPaletteConfig
import id.dwiki.pusatpribadi.ui.theme.randomPalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
class KustomisasiGroupsTest {
    @get:Rule val rule = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    @After fun tearDown() = scope.cancel()

    private lateinit var store: SettingsStore

    private fun render() {
        val ds = PreferenceDataStoreFactory.create(scope = scope) { tmp.newFile("g.preferences_pb") }
        store = SettingsStore(ds)
        rule.setContent { PusatTheme { KustomisasiScreen(store, onBack = {}, random = kotlin.random.Random(42)) } }
    }

    @Test
    fun onlyOneGroupOpenAtATime() {
        render()
        rule.onNodeWithText("Palet warna").assertExists()
        rule.onNodeWithText("Gaya kartu notifikasi").assertDoesNotExist()
        rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasTestTag("group-Gaya"))
        rule.onNodeWithTag("group-Gaya").performClick()
        rule.onNodeWithText("Gaya kartu notifikasi").assertExists()
        rule.onNodeWithText("Palet warna").assertDoesNotExist()
    }

    @Test
    fun syncRowAlwaysAtBottom() {
        render()
        rule.onNodeWithTag("group-Tampilan").performClick() // close the default-open group
        rule.onNodeWithText("Sinkronisasi preferensi").assertExists()
    }

    @Test
    fun acakDoesNotSaveUntilTerapkan() {
        render()
        rule.onNodeWithText("Kustom").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitUntil(5000) { runBlocking { store.customThemeJson.first() } != null }
        rule.waitForIdle()
        val before = runBlocking { store.customThemeJson.first() }
        rule.onNodeWithTag("acak").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        assertEquals(before, runBlocking { store.customThemeJson.first() })
        rule.onNodeWithTag("terapkan").performSemanticsAction(SemanticsActions.OnClick)
        // Terapkan saves on Dispatchers.IO; waitForIdle does not wait for that write.
        rule.waitUntil(5000) { runBlocking { store.customThemeJson.first() } != before }
        val applied = encodeCustomPaletteConfig(randomPalette(kotlin.random.Random(42)))
        assertEquals(applied, runBlocking { store.customThemeJson.first() })
    }
}
