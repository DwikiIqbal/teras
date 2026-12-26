package id.dwiki.pusatpribadi.ui.review

import id.dwiki.pusatpribadi.ui.VmTestBase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class ReviewViewModelTest : VmTestBase() {
    private val items = """[{"id":11,"package":"id.dana","title":"DANA","text":"Kamu kirim Rp50.000","posted_at":"2026-12-10T05:00:00Z"},
        {"id":12,"package":"id.dana","title":"DANA","text":"Promo","posted_at":"2026-12-10T06:00:00Z"}]"""

    @Test
    fun ignorePostsActionAndRemovesItem() = runBlocking<Unit> {
        reply(items)
        reply("""{"id":12,"status":"ignored"}""")
        reply("""[{"id":11,"package":"id.dana","title":"DANA","text":"Kamu kirim Rp50.000","posted_at":"2026-12-10T05:00:00Z"}]""")  // refreshed list
        val vm = ReviewViewModel(repo())
        vm.refresh()
        withTimeout(5_000) { vm.ui.first { it.items.size == 2 } }
        next()
        vm.ignore(12)
        val req = next()
        assertEquals("/v1/review/12", req.path)
        assertEquals("""{"action":"ignore"}""", req.body.readUtf8())
        withTimeout(5_000) { vm.ui.first { it.items.map { i -> i.id } == listOf(11L) } }
    }

    @Test
    fun makeTransactionPostsForm() = runBlocking<Unit> {
        reply(items)
        reply("""{"id":11,"status":"parsed","transaction_id":40}""")
        reply("""[{"id":12,"package":"id.dana","title":"DANA","text":"Promo","posted_at":"2026-12-10T06:00:00Z"}]""")
        val vm = ReviewViewModel(repo())
        vm.refresh()
        withTimeout(5_000) { vm.ui.first { it.items.size == 2 } }
        next()
        vm.makeTransaction(11, direction = "out", amount = "50rb", name = "BUDI", category = "Makan")
        assertEquals("""{"action":"transaction","direction":"out","amount_idr":50000,"counterparty":"BUDI","category":"Makan"}""",
            next().body.readUtf8())
        withTimeout(5_000) { vm.ui.first { it.items.size == 1 } }
    }

    @Test
    fun emailItemUsesEmailRouteAndKeepsTheNotificationWithTheSameId() = runBlocking<Unit> {
        reply("""[{"id":11,"source":"email","package":"invoice@mail.anthropic.com","title":"Receipt","text":"$20.00",
            "posted_at":"2026-12-10T06:00:00Z"},
            {"id":11,"package":"id.dana","title":"DANA","text":"Kamu kirim Rp50.000","posted_at":"2026-12-10T05:00:00Z"}]""")
        reply("""{"id":11,"status":"parsed","transaction_id":41}""")
        reply("""[{"id":11,"package":"id.dana","title":"DANA","text":"Kamu kirim Rp50.000","posted_at":"2026-12-10T05:00:00Z"}]""")
        val vm = ReviewViewModel(repo())
        vm.refresh()
        withTimeout(5_000) { vm.ui.first { it.items.size == 2 } }
        next()
        vm.makeTransaction(11, direction = "out", amount = "330rb", name = "Anthropic", category = null, source = "email")
        assertEquals("/v1/review/email/11", next().path)
        withTimeout(5_000) { vm.ui.first { it.items.map { i -> i.source } == listOf("notification") } }
    }

    @Test
    fun restoreMovesItemBack() = runBlocking<Unit> {
        val dismissed = """{"id":12,"package":"id.dana","title":"DANA","text":"Promo","posted_at":"2026-12-10T06:00:00Z"}"""
        reply("[$dismissed]")
        val vm = ReviewViewModel(repo())
        vm.loadDismissed()
        withTimeout(5_000) { vm.ui.first { it.dismissed.size == 1 } }
        assertEquals("/v1/review/dismissed", next().path)
        reply("{}")                 // restore
        reply("[]")                 // dismissed reloaded
        reply("[$dismissed]")       // review reloaded
        vm.restore(12)
        assertEquals("/v1/review/12/restore", next().path)
        assertEquals("/v1/review/dismissed", next().path)
        assertEquals("/v1/review", next().path)
        withTimeout(5_000) { vm.ui.first { it.dismissed.isEmpty() && it.items.map { i -> i.id } == listOf(12L) } }
    }

    @Test
    fun badAmountStaysLocal() {
        val vm = ReviewViewModel(repo())
        vm.makeTransaction(11, "out", "lima puluh", "BUDI", "Makan")
        assertEquals("Nominal tidak terbaca", vm.ui.value.message)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun reviewUsesServerCategories() = runBlocking<Unit> {
        reply("""[{"id":1,"name":"Makan","colour_token":"orange/main","icon":"x","kind":"spending","created_by":"system"},
            {"id":9,"name":"Hasil jualan","colour_token":"orange/main","icon":"x","kind":"spending","created_by":"gemini"}]""")
        val vm = ReviewViewModel(repo())
        vm.loadCategories()
        withTimeout(5_000) { vm.ui.first { it.categories.isNotEmpty() } }
        assertEquals(listOf("Makan", "Hasil jualan"), vm.ui.value.categories)
        assertEquals("/v1/categories?kind=spending", next().path)
    }
}
