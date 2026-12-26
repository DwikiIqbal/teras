package id.dwiki.pusatpribadi.ui.investasi

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.data.DuitRepository
import id.dwiki.pusatpribadi.data.MemoryJsonCache
import id.dwiki.pusatpribadi.data.remote.PusatApi
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import kotlinx.serialization.json.Json
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class InvestasiScreenTest {
    @get:Rule val compose = createComposeRule()

    private val directExecutor = object : AbstractExecutorService() {
        override fun shutdown() {}
        override fun shutdownNow(): List<Runnable> = emptyList()
        override fun isShutdown() = false
        override fun isTerminated() = false
        override fun awaitTermination(timeout: Long, unit: TimeUnit) = true
        override fun execute(command: Runnable) = command.run()
    }

    private fun fakeApi(body: String): PusatApi {
        val json = Json { ignoreUnknownKeys = true }
        val client = OkHttpClient.Builder()
            .dispatcher(Dispatcher(directExecutor))
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        return Retrofit.Builder()
            .baseUrl("https://localhost/")
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(PusatApi::class.java)
    }

    private fun show(body: String) {
        val api = fakeApi(body)
        val repo = DuitRepository(api = { api }, cache = MemoryJsonCache())
        compose.setContent { PusatTheme { InvestasiScreen(repo, reloadKey = 0, onRecord = {}) } }
    }

    private fun waitForBibit() {
        compose.waitForIdle()
        compose.onNodeWithText("Bibit").assertExists()
    }

    @Test
    fun investasiShowsStockbitAndEmasRows() {
        show("""{"bibit":{"net_in":0},"reptile":{},"stockbit":{"net_in":200000},"emas":{"net_in":40000},"movements":[]}""")
        waitForBibit()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Rp200.000"))
        compose.onNodeWithText("Stockbit").assertExists()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Rp40.000"))
        compose.onNodeWithText("EmasDigi").assertExists()
    }

    @Test
    fun olderServerWithoutStockbitStillLoads() {
        show("""{"bibit":{"net_in":0},"reptile":{},"movements":[]}""")
        waitForBibit()
    }
}
