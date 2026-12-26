package id.dwiki.pusatpribadi.ui.keep

import id.dwiki.pusatpribadi.data.remote.ApiFactory
import id.dwiki.pusatpribadi.data.remote.ChecklistItemDto
import id.dwiki.pusatpribadi.data.remote.KeepNotePatchIn
import id.dwiki.pusatpribadi.ui.VmTestBase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepViewModelTest : VmTestBase() {
    private fun keepVm() = KeepViewModel(api = { ApiFactory.create(server.url("/").toString(), "t0k") })

    private val textNoteJson = """{
        "id": 1,
        "keep_id": "k-1",
        "title": "Belanja",
        "body": "Beli kopi dan roti",
        "list_items": null,
        "color": "YELLOW",
        "pinned": true,
        "archived": false,
        "labels": ["pribadi"],
        "has_attachments": false,
        "updated_at": "2026-12-15T01:00:00Z",
        "dirty": false
    }"""

    private val checklistNoteJson = """{
        "id": 2,
        "keep_id": "k-2",
        "title": "Checklist Tugas",
        "body": "",
        "list_items": [
            {"text": "Bikin slide", "checked": false},
            {"text": "Kirim email", "checked": true}
        ],
        "color": "DEFAULT",
        "pinned": false,
        "archived": false,
        "labels": ["kuliah"],
        "has_attachments": true,
        "updated_at": "2026-12-15T01:05:00Z",
        "dirty": false
    }"""

    private val okStatusJson = """{
        "configured": true,
        "last_ok_at": "2026-12-15T01:00:00Z",
        "last_error_at": null,
        "last_error": null
    }"""

    private val errStatusJson = """{
        "configured": true,
        "last_ok_at": "2026-12-14T23:00:00Z",
        "last_error_at": "2026-12-15T01:10:00Z",
        "last_error": "BadAuthentication: Master Token kedaluwarsa"
    }"""

    @Test
    fun loadsNotesAndStatus() = runBlocking<Unit> {
        reply("[$textNoteJson,$checklistNoteJson]")
        reply(okStatusJson)

        val vm = keepVm()
        vm.refresh()

        val ui = withTimeout(5_000) { vm.ui.first { !it.loading && it.notes.size == 2 && it.status != null } }
        assertEquals(2, ui.notes.size)
        assertEquals("Belanja", ui.notes[0].title)
        assertTrue(ui.notes[0].pinned)
        assertTrue(ui.notes[1].hasAttachments)
        assertEquals(true, ui.status?.configured)
        assertFalse(ui.syncDisconnected)
        assertNull(ui.status?.lastError)

        val paths = listOf(next().path!!, next().path!!)
        assertTrue(paths.any { it.startsWith("/v1/keep/notes") })
        assertTrue(paths.any { it == "/v1/keep/status" })
    }

    @Test
    fun createsTextAndChecklistNotes() = runBlocking<Unit> {
        reply("""{
            "id": 10, "keep_id": null, "title": "Ide", "body": "Catat cepat",
            "list_items": null, "color": "DEFAULT", "pinned": false, "archived": false,
            "labels": [], "has_attachments": false, "updated_at": "2026-12-15T02:00:00Z", "dirty": true
        }""")
        reply("""{
            "id": 11, "keep_id": null, "title": "Packing", "body": "",
            "list_items": [{"text": "Charger", "checked": false}],
            "color": "BLUE", "pinned": true, "archived": false,
            "labels": ["trip"], "has_attachments": false, "updated_at": "2026-12-15T02:01:00Z", "dirty": true
        }""")

        val vm = keepVm()
        vm.createNote(title = "Ide", body = "Catat cepat")
        val afterText = withTimeout(5_000) { vm.ui.first { it.notes.any { n -> n.id == 10L } } }
        assertEquals("Catat cepat", afterText.notes.first { it.id == 10L }.body)
        val req1 = next()
        assertEquals("POST", req1.method)
        assertEquals("/v1/keep/notes", req1.path)
        assertTrue(req1.body.readUtf8().contains("Catat cepat"))

        vm.createNote(
            title = "Packing",
            listItems = listOf(ChecklistItemDto(text = "Charger", checked = false)),
            color = "BLUE",
            pinned = true,
            labels = listOf("trip"),
        )
        val afterList = withTimeout(5_000) { vm.ui.first { it.notes.any { n -> n.id == 11L } } }
        val listNote = afterList.notes.first { it.id == 11L }
        assertEquals(1, listNote.listItems?.size)
        assertEquals("Charger", listNote.listItems?.first()?.text)
        val req2 = next()
        assertEquals("POST", req2.method)
        assertEquals("/v1/keep/notes", req2.path)
        assertTrue(req2.body.readUtf8().contains("\"list_items\""))
    }

    @Test
    fun togglesChecklistItem() = runBlocking<Unit> {
        reply("[$checklistNoteJson]")
        reply(okStatusJson)
        reply("""{
            "id": 2,
            "keep_id": "k-2",
            "title": "Checklist Tugas",
            "body": "",
            "list_items": [
                {"text": "Bikin slide", "checked": true},
                {"text": "Kirim email", "checked": true}
            ],
            "color": "DEFAULT",
            "pinned": false,
            "archived": false,
            "labels": ["kuliah"],
            "has_attachments": true,
            "updated_at": "2026-12-15T02:05:00Z",
            "dirty": true
        }""")

        val vm = keepVm()
        vm.refresh()
        withTimeout(5_000) { vm.ui.first { it.notes.size == 1 } }
        next(); next()

        vm.toggleChecklistItem(noteId = 2L, itemIndex = 0)
        val req = next()
        assertEquals("PATCH", req.method)
        assertEquals("/v1/keep/notes/2", req.path)
        val sentBody = req.body.readUtf8()
        assertTrue(sentBody.contains("\"list_items\""))
        assertTrue(sentBody.contains("\"checked\":true"))

        val updated = withTimeout(5_000) {
            vm.ui.first { it.notes.firstOrNull()?.listItems?.firstOrNull()?.checked == true }
        }
        assertTrue(updated.notes.first().listItems!!.first().checked)
    }

    @Test
    fun archivesAndDeletesNote() = runBlocking<Unit> {
        reply("[$textNoteJson,$checklistNoteJson]")
        reply(okStatusJson)
        reply("""{
            "id": 1, "keep_id": "k-1", "title": "Belanja", "body": "Beli kopi dan roti",
            "list_items": null, "color": "YELLOW", "pinned": true, "archived": true,
            "labels": ["pribadi"], "has_attachments": false, "updated_at": "2026-12-15T02:10:00Z", "dirty": true
        }""")
        reply("", 204)

        val vm = keepVm()
        vm.refresh()
        val loaded = withTimeout(5_000) { vm.ui.first { it.notes.size == 2 } }
        next(); next()

        vm.toggleArchive(loaded.notes.first { it.id == 1L })
        val patchReq = next()
        assertEquals("PATCH", patchReq.method)
        assertEquals("/v1/keep/notes/1", patchReq.path)
        assertTrue(patchReq.body.readUtf8().contains("\"archived\":true"))

        val afterArchive = withTimeout(5_000) { vm.ui.first { it.notes.size == 1 } }
        assertEquals(2L, afterArchive.notes.single().id)

        vm.deleteNote(2L)
        val delReq = next()
        assertEquals("DELETE", delReq.method)
        assertEquals("/v1/keep/notes/2", delReq.path)

        val afterDelete = withTimeout(5_000) { vm.ui.first { it.notes.isEmpty() } }
        assertTrue(afterDelete.notes.isEmpty())
    }

    @Test
    fun surfacesSyncErrorBannerWithoutLosingCachedNotes() = runBlocking<Unit> {
        reply("[$textNoteJson]")
        reply(errStatusJson)
        reply("""{"ok":false,"pulled":0,"pushed":0,"error":"BadAuthentication"}""")
        reply("[$textNoteJson]")
        reply(errStatusJson)

        val vm = keepVm()
        vm.refresh()

        val ui = withTimeout(5_000) { vm.ui.first { it.notes.size == 1 && it.status != null } }
        assertTrue(ui.syncDisconnected)
        assertEquals("BadAuthentication: Master Token kedaluwarsa", ui.status?.lastError)
        assertEquals("Belanja", ui.notes.single().title)
        next(); next()

        vm.syncNow()
        val syncReq = next()
        assertEquals("POST", syncReq.method)
        assertEquals("/v1/keep/sync", syncReq.path)

        val afterSync = withTimeout(5_000) { vm.ui.first { !it.syncing && it.message != null } }
        assertTrue(afterSync.syncDisconnected)
        assertEquals(1, afterSync.notes.size)
        assertEquals("Belanja", afterSync.notes.single().title)
        assertTrue(afterSync.message!!.contains("BadAuthentication"))
    }

    @Test
    fun checklistToTextConversionEmitsExplicitNullListItems() = runBlocking<Unit> {
        reply("[$checklistNoteJson]")
        reply(okStatusJson)
        reply("""{
            "id": 2, "keep_id": "k-2", "title": "Checklist Tugas", "body": "Jadi teks biasa",
            "list_items": null, "color": "DEFAULT", "pinned": false, "archived": false,
            "labels": ["kuliah"], "has_attachments": true, "updated_at": "2026-12-15T02:20:00Z", "dirty": true
        }""")

        val vm = keepVm()
        vm.refresh()
        withTimeout(5_000) { vm.ui.first { it.notes.size == 1 } }
        next(); next()

        vm.updateNote(
            id = 2L,
            patch = KeepNotePatchIn(
                body = "Jadi teks biasa",
                listItems = null,
                clearListItems = true,
            ),
        )
        val req = next()
        assertEquals("PATCH", req.method)
        assertEquals("/v1/keep/notes/2", req.path)
        val raw = req.body.readUtf8()
        assertTrue("Expected explicit null list_items, got: $raw", raw.contains("\"list_items\":null"))

        val updated = withTimeout(5_000) { vm.ui.first { it.notes.firstOrNull()?.listItems == null } }
        assertNull(updated.notes.single().listItems)
        assertEquals("Jadi teks biasa", updated.notes.single().body)
        // Normal patch without clearListItems omits list_items.
        assertFalse(KeepNotePatchIn(title = "Only title").toJson().containsKey("list_items"))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun searchDebouncesCancelsPriorAndSkipsStatusFetch() = runBlocking<Unit> {
        val testDispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(testDispatcher)
        reply("[$textNoteJson]")
        val vm = keepVm()
        vm.setQuery("b")
        vm.setQuery("be")
        vm.setQuery("bel")
        assertEquals(0, server.requestCount)

        testDispatcher.scheduler.advanceTimeBy(251L)
        testDispatcher.scheduler.runCurrent()

        val ui = withTimeout(5_000) { vm.ui.first { !it.loading && it.notes.size == 1 } }
        assertEquals("bel", ui.query)
        val req = next()
        assertEquals("/v1/keep/notes?archived=false&label=&q=bel", req.path)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun retainsKnownLabelsAndSelectedLabelWhenFilterReturnsEmpty() = runBlocking<Unit> {
        reply("[$textNoteJson,$checklistNoteJson]")
        reply(okStatusJson)
        reply("[]")

        val vm = keepVm()
        vm.refresh()
        val initial = withTimeout(5_000) { vm.ui.first { it.notes.size == 2 && it.status != null } }
        assertEquals(listOf("kuliah", "pribadi"), initial.availableLabels)
        next(); next()

        vm.setLabelFilter("kuliah")
        val afterEmpty = withTimeout(5_000) { vm.ui.first { !it.loading && it.selectedLabel == "kuliah" && it.notes.isEmpty() } }
        assertEquals(listOf("kuliah", "pribadi"), afterEmpty.availableLabels)
        val req = next()
        assertEquals("/v1/keep/notes?archived=false&label=kuliah&q=", req.path)
        assertEquals(3, server.requestCount) // did not re-fetch /v1/keep/status
    }
}
