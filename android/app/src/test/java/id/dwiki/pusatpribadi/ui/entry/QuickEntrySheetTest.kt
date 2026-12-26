package id.dwiki.pusatpribadi.ui.entry

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.data.DuitRepository
import id.dwiki.pusatpribadi.data.MemoryJsonCache
import id.dwiki.pusatpribadi.data.remote.ApiFactory
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class QuickEntrySheetTest {
    @get:Rule val compose = createComposeRule()
    private val server = MockWebServer()

    @After fun tearDown() { server.shutdown() }

    private fun vm(): QuickEntryViewModel {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setBody(
                when {
                    request.path!!.startsWith("/v1/wallets") ->
                        """[{"id":1,"name":"Jago","kind":"bank"},{"id":2,"name":"Tunai","kind":"cash"}]"""
                    request.path!!.contains("kind=income") ->
                        """[{"name":"Gaji","colour_token":"orange/main","icon":"gaji","kind":"income"}]"""
                    request.path!!.startsWith("/v1/categories") ->
                        """[{"name":"Makan","colour_token":"orange/main","icon":"makan","kind":"spending"}]"""
                    else -> "[]"
                })
        }
        server.start()
        return QuickEntryViewModel(DuitRepository(api = { ApiFactory.create(server.url("/").toString(), "t") },
            cache = MemoryJsonCache()))
    }

    private fun show(start: EntryTab = EntryTab.Keluar) {
        val v = vm()
        compose.setContent { PusatTheme { QuickEntryContent(v, start) } }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Jago").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun topSwitchHasThreeChoices() {
        show()
        listOf("Pengeluaran", "Pemasukan", "Transfer").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithText("Makan").assertExists()
    }

    @Test
    fun incomeShowsIncomeCategories() {
        show()
        compose.onNodeWithText("Pemasukan").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Gaji").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Makan").assertDoesNotExist()
    }

    @Test
    fun transferDisablesSameWallet() {
        show(EntryTab.Transfer)
        compose.onNodeWithTag("dari-Jago").performClick()
        compose.onNodeWithTag("ke-Jago").assertIsNotEnabled()
    }
}
