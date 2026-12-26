package id.dwiki.pusatpribadi.capture

import id.dwiki.pusatpribadi.data.remote.ApiFactory
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoryUndoOutcomeTest {
    private fun run(res: MockResponse?, block: (Boolean) -> Unit) = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            res?.let { server.enqueue(it) }
            val api = ApiFactory.create(server.url("/").toString(), "t")
            block(undoCategoryOutcome(api, 7))
        } finally { server.shutdown() }
    }

    @Test fun settledCodesCancel() {
        for (c in listOf(200, 404, 409)) run(MockResponse().setResponseCode(c).setBody("{}")) { assertTrue("$c", it) }
    }

    @Test fun serverErrorKeepsNotice() = run(MockResponse().setResponseCode(500)) { assertFalse(it) }

    @Test fun networkErrorKeepsNotice() =
        run(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START)) { assertFalse(it) }

    @Test fun nullApiKeepsNotice() = runBlocking { assertFalse(undoCategoryOutcome(null, 7)) }
}
