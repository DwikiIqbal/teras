package id.dwiki.pusatpribadi.ui.entry

import id.dwiki.pusatpribadi.ui.VmTestBase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuickEntryViewModelTest : VmTestBase() {
    @Test
    fun suggestionsFillNoteAndCategory() = runBlocking<Unit> {
        reply("""[{"note":"jual dimsum","category":"Penjualan"},{"note":"jual kopi","category":null},{"note":"juara","category":"Lain"}]""")
        val vm = QuickEntryViewModel(repo(), suggestDebounceMs = 0)
        vm.suggest("ju", "income")
        withTimeout(5_000) { vm.ui.first { it.suggestions.size == 3 } }
        assertEquals("/v1/notes/suggest?prefix=ju&kind=income", next().path)
        val pick = vm.ui.value.suggestions[0]
        assertEquals("jual dimsum", pick.note)
        assertEquals("Penjualan", categoryAfterSuggestion(pick, null))
        assertEquals("Kiriman", categoryAfterSuggestion(pick, "Kiriman"))
        assertNull(categoryAfterSuggestion(vm.ui.value.suggestions[1], null))
    }

    @Test
    fun suggestionsSkipShortOtherTabsAndFailures() = runBlocking<Unit> {
        val vm = QuickEntryViewModel(repo(), suggestDebounceMs = 0)
        vm.suggest("j", "spending")
        vm.suggest("jual", null)
        assertEquals(0, server.requestCount)
        reply("oops", code = 500)
        vm.suggest("jual", "spending")
        next()
        assertEquals(emptyList<Any>(), vm.ui.value.suggestions)
        assertNull(vm.ui.value.message)
    }

    @Test
    fun amountInput() {
        assertEquals(15_000L, parseAmountInput("15rb"))
        assertEquals(15_000L, parseAmountInput("15k"))
        assertEquals(1_500_000L, parseAmountInput("1,5jt"))
        assertEquals(1_500_000L, parseAmountInput("Rp1.500.000"))
        assertEquals(250_000L, parseAmountInput("250000"))
        assertNull(parseAmountInput("banyak"))
        assertNull(parseAmountInput("0"))
    }

    @Test
    fun cashPostsTypeAndText() = runBlocking<Unit> {
        reply("""{"id":3,"type":"cash"}""")
        val vm = QuickEntryViewModel(repo())
        vm.cash("makan 15rb")
        assertEquals("""{"type":"cash","text":"makan 15rb"}""", next().body.readUtf8())
        withTimeout(5_000) { vm.ui.first { it.saved } }
    }

    @Test
    fun spendingFormPostsTypedBody() = runBlocking<Unit> {
        reply("""{"id":4,"type":"cash"}""")
        val vm = QuickEntryViewModel(repo())
        vm.saveFlow("out", "25rb", " nasi ", "Jago", "Makan", java.time.LocalDate.of(2026, 12, 11))
        assertEquals("""{"type":"cash","amount_idr":25000,"direction":"out","date":"2026-12-11","note":"nasi","wallet":"Jago","category":"Makan"}""",
            next().body.readUtf8())
        withTimeout(5_000) { vm.ui.first { it.saved } }
    }

    @Test
    fun incomeFormPostsIn() = runBlocking<Unit> {
        reply("""{"id":5,"type":"cash"}""")
        val vm = QuickEntryViewModel(repo())
        vm.saveFlow("in", "1,5jt", "", "Tunai", null, null)
        assertEquals("""{"type":"cash","amount_idr":1500000,"direction":"in","wallet":"Tunai"}""", next().body.readUtf8())
    }

    @Test
    fun transferPostsBothWallets() = runBlocking<Unit> {
        reply("""{"id":6,"type":"transfer"}""")
        val vm = QuickEntryViewModel(repo())
        vm.saveTransfer("Tunai", "Jago", "200rb", null, "setor")
        assertEquals("""{"type":"transfer","amount_idr":200000,"note":"setor","from_wallet":"Tunai","to_wallet":"Jago"}""",
            next().body.readUtf8())
    }

    @Test
    fun transferSameWalletBlockedLocally() {
        val vm = QuickEntryViewModel(repo())
        vm.saveTransfer("Jago", "Jago", "200rb", null, "")
        assertEquals("Dompet asal dan tujuan harus berbeda", vm.ui.value.message)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun badAmountStaysLocal() {
        val vm = QuickEntryViewModel(repo())
        vm.saveFlow("out", "banyak", "", "Tunai", null, null)
        assertEquals(AMOUNT_UNREADABLE, vm.ui.value.message)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun loadOptionsFetchesWalletsAndBothCategoryKinds() = runBlocking<Unit> {
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest) = okhttp3.mockwebserver.MockResponse().setBody(
                when {
                    request.path!!.startsWith("/v1/wallets") -> """[{"id":1,"name":"Jago","kind":"bank"},{"id":2,"name":"Tunai","kind":"cash"}]"""
                    request.path!!.contains("kind=income") -> """[{"name":"Gaji","colour_token":"orange/main","icon":"gaji","kind":"income"}]"""
                    request.path!!.startsWith("/v1/categories") -> """[{"name":"Makan","colour_token":"orange/main","icon":"makan","kind":"spending"}]"""
                    else -> "[]"
                })
        }
        val vm = QuickEntryViewModel(repo())
        vm.loadOptions()
        withTimeout(5_000) { vm.ui.first { it.wallets.size == 2 && it.incomeCategories.isNotEmpty() && it.spendingCategories.isNotEmpty() } }
        assertEquals(listOf("Gaji"), vm.ui.value.incomeCategories)
        assertEquals(listOf("Makan"), vm.ui.value.spendingCategories)
    }

    @Test
    fun cashShowsServerMessageOn422() = runBlocking<Unit> {
        reply("""{"detail":"Nominal tidak terbaca"}""", 422)
        val vm = QuickEntryViewModel(repo())
        vm.cash("makan siang")
        withTimeout(5_000) { vm.ui.first { it.message == "Nominal tidak terbaca" } }
        assertEquals(false, vm.ui.value.saved)
    }

    @Test
    fun bibitReptileAndGoalBodies() = runBlocking<Unit> {
        repeat(3) { reply("""{"id":1,"type":"x"}""") }
        val vm = QuickEntryViewModel(repo())
        vm.bibit("2,4jt")
        assertEquals("""{"type":"bibit_snapshot","amount_idr":2400000}""", next().body.readUtf8())
        vm.reptile("reptile_cash_profit", "300rb")
        assertEquals("""{"type":"reptile_cash_profit","amount_idr":300000}""", next().body.readUtf8())
        vm.goal(2, "100rb")
        assertEquals("""{"type":"goal_contribution","amount_idr":100000,"goal_id":2}""", next().body.readUtf8())
    }

    @Test
    fun unreadableAmountNeverCallsServer() {
        val vm = QuickEntryViewModel(repo())
        vm.bibit("banyak")
        assertEquals("Nominal tidak terbaca", vm.ui.value.message)
        assertEquals(0, server.requestCount)
    }
}
