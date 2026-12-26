package id.dwiki.pusatpribadi.ui.detail

import id.dwiki.pusatpribadi.data.remote.TransactionDto
import id.dwiki.pusatpribadi.ui.VmTestBase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransactionDetailViewModelTest : VmTestBase() {
    @Test
    fun applyToPastSendsCategoryRememberAndApplyPast() = runBlocking<Unit> {
        reply(TX_JSON)
        val vm = TransactionDetailViewModel(repo(), tx())
        vm.applyToPast()
        assertEquals("""{"category":"Makan","remember":true,"apply_past":true}""", next().body.readUtf8())
        withTimeout(5_000) { vm.ui.first { it.message == "Diterapkan ke transaksi lama" } }
    }

    @Test
    fun changingCategoryWithoutRemember() = runBlocking<Unit> {
        reply(TX_JSON.replace("\"Makan\"", "\"Transport\""))
        val vm = TransactionDetailViewModel(repo(), tx())
        vm.setRemember(false)
        vm.setCategory("Transport")
        val req = next()
        assertEquals("PATCH", req.method)
        assertEquals("/v1/transactions/7", req.path)
        assertEquals("""{"category":"Transport","remember":false}""", req.body.readUtf8())
        withTimeout(5_000) { vm.ui.first { it.tx.category == "Transport" } }
    }

    @Test
    fun investmentTag() = runBlocking<Unit> {
        reply(TX_JSON)
        val vm = TransactionDetailViewModel(repo(), tx())
        vm.markInvestment("reptile_profit")
        assertEquals("""{"kind":"investment","investment_type":"reptile_profit","remember":true}""", next().body.readUtf8())
        withTimeout(5_000) { vm.ui.first { !it.busy } }
    }

    @Test
    fun transferAndGoalLink() = runBlocking<Unit> {
        reply(TX_JSON); reply(TX_JSON)
        val vm = TransactionDetailViewModel(repo(), tx())
        vm.markKind("transfer")
        assertEquals("""{"kind":"transfer","remember":true}""", next().body.readUtf8())
        withTimeout(5_000) { vm.ui.first { !it.busy } }
        vm.linkGoal(2)
        assertEquals("""{"goal_id":2}""", next().body.readUtf8())
        withTimeout(5_000) { vm.ui.first { !it.busy } }
    }

    @Test
    fun moveFromAnotherWalletSendsThatWallet() = runBlocking<Unit> {
        reply(TX_JSON); reply(TX_JSON)
        val vm = TransactionDetailViewModel(repo(), tx())
        vm.markTransfer("BRImo")
        assertEquals("""{"kind":"transfer","remember":true,"other_wallet":"BRImo"}""", next().body.readUtf8())
        withTimeout(5_000) { vm.ui.first { !it.busy } }
        vm.markKind("income")
        assertEquals("""{"kind":"income","remember":true}""", next().body.readUtf8())
        withTimeout(5_000) { vm.ui.first { !it.busy } }
    }

    @Test
    fun deleteAnySourceButAdjustment() = runBlocking<Unit> {
        server.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(204))
        val vm = TransactionDetailViewModel(repo(), tx())
        assertTrue(vm.ui.value.canDelete)
        vm.delete()
        assertEquals("DELETE", next().method)
        withTimeout(5_000) { vm.ui.first { it.deleted } }
    }

    @Test
    fun saveEditsSendsExactChangedFields() = runBlocking<Unit> {
        val updatedJson = """{"id":7,"occurred_at":"2026-12-11T08:30:00Z","wallet":"BRImo","direction":"in",
            "amount_idr":50000,"counterparty":"KOPI KENANGAN","category":"Makan","kind":"income","source":"notification"}"""
        reply(updatedJson)
        val vm = TransactionDetailViewModel(repo(), tx())
        vm.saveEdits(
            amountIdr = 50_000L,
            counterparty = "KOPI KENANGAN",
            wallet = "BRImo",
            direction = "in",
            occurredAt = "2026-12-11T08:30:00Z",
        )
        val req = next()
        assertEquals("PATCH", req.method)
        assertEquals("/v1/transactions/7", req.path)
        val body = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
        assertEquals(setOf("amount_idr", "counterparty", "wallet", "direction", "occurred_at"), body.keys)
        assertEquals(50_000L, body["amount_idr"]!!.jsonPrimitive.content.toLong())
        assertEquals("KOPI KENANGAN", body["counterparty"]!!.jsonPrimitive.content)
        assertEquals("BRImo", body["wallet"]!!.jsonPrimitive.content)
        assertEquals("in", body["direction"]!!.jsonPrimitive.content)
        assertEquals("2026-12-11T08:30:00Z", body["occurred_at"]!!.jsonPrimitive.content)
        withTimeout(5_000) { vm.ui.first { !it.busy && it.tx.amountIdr == 50_000L } }
        assertEquals("Perubahan disimpan", vm.ui.value.message)
    }

    @Test
    fun saveEditsTransferSendsOtherWalletAndToAmount() = runBlocking<Unit> {
        val transferTx = TransactionDto(
            id = 9, occurredAt = "2026-12-10T05:00:00Z", wallet = "BRImo", direction = "out",
            amountIdr = 100_000, counterparty = "Top up", category = null, kind = "transfer",
            source = "notification", toWallet = "DANA", toAmountIdr = 100_000,
        )
        val updatedJson = """{"id":9,"occurred_at":"2026-12-10T05:00:00Z","wallet":"BRImo","direction":"out",
            "amount_idr":100000,"counterparty":"Top up","category":null,"kind":"transfer","source":"notification",
            "to_wallet":"ShopeePay","to_amount_idr":99000}"""
        reply(updatedJson)
        val vm = TransactionDetailViewModel(repo(), transferTx)
        vm.saveEdits(
            amountIdr = 100_000L,
            toAmountIdr = 99_000L,
            otherWallet = "ShopeePay",
        )
        val req = next()
        val body = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
        assertEquals(setOf("other_wallet", "to_amount_idr"), body.keys)
        assertEquals("ShopeePay", body["other_wallet"]!!.jsonPrimitive.content)
        assertEquals(99_000L, body["to_amount_idr"]!!.jsonPrimitive.content.toLong())
        withTimeout(5_000) { vm.ui.first { !it.busy && it.tx.toWallet == "ShopeePay" } }
    }

    @Test
    fun saveEditsRejectsZeroOrNegativeAmountLocally() = runBlocking<Unit> {
        val vm = TransactionDetailViewModel(repo(), tx())
        vm.saveEdits(amountIdr = 0L)
        assertEquals(INVALID_AMOUNT, vm.ui.value.message)
        assertEquals(0, server.requestCount)

        vm.saveEdits(amountIdr = -10_000L)
        assertEquals(INVALID_AMOUNT, vm.ui.value.message)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun adjustmentTransactionBlocksSaveAndEdits() = runBlocking<Unit> {
        val adjTx = TransactionDto(
            id = 12, occurredAt = "2026-12-10T05:00:00Z", wallet = "DANA", direction = "in",
            amountIdr = 15_000, counterparty = "Penyesuaian saldo", category = null,
            kind = "adjustment", source = "manual",
        )
        val vm = TransactionDetailViewModel(repo(), adjTx)
        assertTrue(vm.ui.value.isAdjustment)
        assertFalse(vm.ui.value.isEditable)
        assertFalse(vm.ui.value.canDelete)

        vm.saveEdits(amountIdr = 20_000L)
        assertEquals(ADJUSTMENT_READ_ONLY, vm.ui.value.message)
        assertEquals(0, server.requestCount)

        vm.setCategory("Makan")
        assertEquals(ADJUSTMENT_READ_ONLY, vm.ui.value.message)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun formatDigitsWithDotsFormatsThousands() {
        assertEquals("", formatDigitsWithDots(""))
        assertEquals("0", formatDigitsWithDots("0"))
        assertEquals("25.000", formatDigitsWithDots("25000"))
        assertEquals("1.500.000", formatDigitsWithDots("001500000"))
    }
}
