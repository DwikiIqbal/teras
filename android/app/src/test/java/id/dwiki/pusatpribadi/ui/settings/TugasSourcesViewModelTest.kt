package id.dwiki.pusatpribadi.ui.settings

import id.dwiki.pusatpribadi.data.MemoryJsonCache
import id.dwiki.pusatpribadi.data.TugasRepository
import id.dwiki.pusatpribadi.data.remote.ApiFactory
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TugasSourcesViewModelTest {
    private lateinit var server: MockWebServer

    @Before fun setUp() { server = MockWebServer().apply { start() } }
    @After fun tearDown() { server.shutdown() }

    private fun vm() = TugasSourcesViewModel(
        TugasRepository(api = { ApiFactory.create(server.url("/").toString(), "t0k") }, cache = MemoryJsonCache()),
    )

    @Test
    fun savingPostsMoodleSourceAndClearsField() = runTest {
        server.enqueue(MockResponse().setBody("""{"id":2,"kind":"moodle","name":"IFLab","has_secret":true}"""))
        val vm = vm()
        vm.onSecretChange("IFLab", "abc123")
        assertTrue(vm.save("IFLab"))
        val body = server.takeRequest().body.readUtf8()
        assertEquals(
            """{"kind":"moodle","name":"IFLab","base_url":"https://praktikum-iflab.gunadarma.ac.id","secret":"abc123"}""",
            body,
        )
        assertEquals("", vm.ui.value.sites.getValue("IFLab").secret)
        assertNull(vm.ui.value.sites.getValue("IFLab").error)
    }

    @Test
    fun icalToggleSendsIcalKind() = runTest {
        server.enqueue(MockResponse().setBody("""{"id":3,"kind":"ical","name":"V-Class","has_secret":true}"""))
        val vm = vm()
        vm.onUseIcalChange("V-Class", true)
        vm.onSecretChange("V-Class", "https://v-class.gunadarma.ac.id/calendar/export_execute.php?x=1")
        assertTrue(vm.save("V-Class"))
        assertTrue(server.takeRequest().body.readUtf8().contains("\"kind\":\"ical\""))
    }

    @Test
    fun rejectedTokenKeepsFieldAndShowsMessage() = runTest {
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"detail":"Token tidak valid"}"""))
        val vm = vm()
        vm.onSecretChange("IFLab", "bad")
        assertEquals(false, vm.save("IFLab"))
        assertEquals("Token tidak valid", vm.ui.value.sites.getValue("IFLab").error)
        assertEquals("bad", vm.ui.value.sites.getValue("IFLab").secret)
    }

    @Test
    fun blankSecretIsNotSent() = runTest {
        assertEquals(false, vm().save("IFLab"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun loginAndSaveExchangesTokenAndClearsCredentials() = runTest {
        server.enqueue(MockResponse().setBody("""{"id":3,"kind":"moodle","name":"V-Class","has_secret":true}"""))
        val vm = vm()
        vm.onUsernameChange("V-Class", "dwiki")
        vm.onPasswordChange("V-Class", "secret-pw")
        assertTrue(vm.loginAndSave("V-Class"))

        val req = server.takeRequest()
        assertEquals("/v1/task-sources/moodle-login", req.path)
        assertEquals(
            """{"name":"V-Class","base_url":"https://v-class.gunadarma.ac.id","username":"dwiki","password":"secret-pw"}""",
            req.body.readUtf8(),
        )
        val form = vm.ui.value.sites.getValue("V-Class")
        assertEquals("", form.username)
        assertEquals("", form.password)
        assertEquals("Token diambil & tersimpan", form.savedMessage)
        assertNull(form.error)
    }

    @Test
    fun blankCredentialsDoNotCallServer() = runTest {
        val vm = vm()
        vm.onUsernameChange("IFLab", "dwiki")
        assertEquals(false, vm.loginAndSave("IFLab"))
        assertEquals("Isi username dan password dulu", vm.ui.value.sites.getValue("IFLab").error)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun loginFailureKeepsErrorAndShowsMessage() = runTest {
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"detail":"Username atau password salah"}"""))
        val vm = vm()
        vm.onUsernameChange("IFLab", "dwiki")
        vm.onPasswordChange("IFLab", "wrong")
        assertEquals(false, vm.loginAndSave("IFLab"))
        assertEquals("Username atau password salah", vm.ui.value.sites.getValue("IFLab").error)
    }

    @Test
    fun ssoTokenIsSavedAsMoodleSource() = runTest {
        server.enqueue(MockResponse().setBody("""{"id":3,"kind":"moodle","name":"V-Class","has_secret":true}"""))
        val vm = vm()
        assertTrue(vm.saveSsoToken("V-Class", "tok456"))
        assertEquals(
            """{"kind":"moodle","name":"V-Class","base_url":"https://v-class.gunadarma.ac.id","secret":"tok456"}""",
            server.takeRequest().body.readUtf8(),
        )
        assertEquals("Login Microsoft berhasil, tersimpan", vm.ui.value.sites.getValue("V-Class").savedMessage)
    }
}
