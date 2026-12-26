package id.dwiki.pusatpribadi.remote

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class RemoteLaptopClientTest {
    @Test
    fun httpBaseFromWsUrlConvertsWssAndStripsPath() {
        assertEquals(
            "https://laptop.example.ts.net:8790",
            RemoteLaptopClient.httpBaseFromWsUrl("wss://laptop.example.ts.net:8790/vnc?token=abc"),
        )
        assertEquals(
            "http://127.0.0.1:8790",
            RemoteLaptopClient.httpBaseFromWsUrl("ws://127.0.0.1:8790/vnc"),
        )
    }

    @Test
    fun clipboardFilesUploadDownloadAndLockSendTokenHeader() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val base = server.url("").toString().trimEnd('/')
            val client = RemoteLaptopClient()

            server.enqueue(MockResponse().setBody("""{"text":"halo 🚀"}"""))
            val clip = client.getClipboard(base, "tok-1")
            assertEquals("halo 🚀", clip)
            assertEquals("tok-1", server.takeRequest().getHeader("X-Teras-Vnc-Token"))

            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            client.setClipboard(base, "tok-1", "dari hp")
            val postReq = server.takeRequest()
            assertEquals("/clipboard", postReq.path)
            assertTrue(postReq.body.readUtf8().contains("dari hp"))

            server.enqueue(
                MockResponse().setBody(
                    """{"path":"Documents","parent":"","entries":[{"name":"a.pdf","path":"Documents/a.pdf","is_dir":false,"size":42,"mtime":1}]}""",
                ),
            )
            val listing = client.listFiles(base, "tok-1", "Documents")
            assertEquals("Documents", listing.path)
            assertEquals(1, listing.entries.size)
            assertEquals("a.pdf", listing.entries.first().name)
            assertEquals("/files?path=Documents", server.takeRequest().path)

            server.enqueue(MockResponse().setBody("file-bytes"))
            val out = ByteArrayOutputStream()
            val n = client.downloadFile(base, "tok-1", "Documents/a.pdf", out)
            assertEquals(10L, n)
            assertEquals("file-bytes", out.toString("UTF-8"))
            assertEquals("/files/download?path=Documents%2Fa.pdf", server.takeRequest().path)

            server.enqueue(MockResponse().setBody("""{"ok":true,"saved_path":"Downloads/TerasTransfer/note.txt","size":5}"""))
            val up = client.uploadFile(base, "tok-1", "note.txt", ByteArrayInputStream("12345".toByteArray()), 5)
            assertTrue(up.ok)
            assertEquals("Downloads/TerasTransfer/note.txt", up.savedPath)
            val upReq = server.takeRequest()
            assertEquals("/files/upload?filename=note.txt", upReq.path)
            assertEquals("12345", upReq.body.readUtf8())

            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            client.lockWorkstation(base, "tok-1")
            assertEquals("/actions/lock", server.takeRequest().path)
        } finally {
            server.shutdown()
        }
    }
}
