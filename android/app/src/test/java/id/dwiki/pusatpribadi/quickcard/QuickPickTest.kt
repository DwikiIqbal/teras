package id.dwiki.pusatpribadi.quickcard

import android.app.NotificationManager
import android.content.Context
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.capture.CapturedNotification
import id.dwiki.pusatpribadi.capture.DirectReplyNotifier
import id.dwiki.pusatpribadi.capture.GuessKind
import id.dwiki.pusatpribadi.capture.QuickNoteTarget
import id.dwiki.pusatpribadi.data.remote.TransactionDto
import id.dwiki.pusatpribadi.ui.components.TransactionRow
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class QuickPickTest {
    @get:Rule
    val compose = createComposeRule()

    private val topUp = "12/12/2026 18:26:52 - Transaksi Top Up ShopeePay 081234567890 sebesar Rp20.250,00 BERHASIL."
    private val target = QuickNoteTarget(7L, "id.co.bri.brimo", "k1", 1_797_074_820_000L, "Asia/Jakarta", "BRImo", topUp)

    @Test
    fun notificationOffersSpendingIncomeAndTransfer() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val captured = CapturedNotification("k1", "id.co.bri.brimo", "BRImo", topUp, topUp, 1_797_074_820_000L, "Asia/Jakarta")
        DirectReplyNotifier(app).prompt(7L, captured)
        val nm = app.getSystemService(NotificationManager::class.java)
        val n = Shadows.shadowOf(nm).getNotification(DirectReplyNotifier.notificationId("id.co.bri.brimo", "k1", 1_797_074_820_000L))
        val actions = (0 until NotificationCompat.getActionCount(n)).map { NotificationCompat.getAction(n, it)!! }
        assertEquals(listOf("Pengeluaran", "Pemasukan", "Transfer"), actions.map { it.title.toString() })
        val kinds = actions.map { a ->
            val intent = Shadows.shadowOf(a.actionIntent).savedIntent
            assertEquals(QuickPickActivity::class.java.name, intent.component?.className)
            assertEquals(target.copy(summary = "BRImo · Transaksi Rp20.250,00"), QuickNoteTarget.fromIntent(intent))
            intent.getStringExtra(QuickPickActivity.EXTRA_KIND)
        }
        assertEquals(listOf("spending", "income", "transfer"), kinds)
    }

    @Test
    fun pickedKindWinsOverTheGuessAndAmountIsPrefilled() {
        val item = cardItemFor(target, "transfer")
        assertEquals(GuessKind.TRANSFER, item.guess.kind)
        assertEquals(20250L, item.guess.amountIdr)
        assertEquals("ShopeePay", item.guess.targetWallet)
        assertEquals(GuessKind.INCOME, cardItemFor(target, "income").guess.kind)
    }

    @Test
    fun unreadableTextStillOpensWithAnEmptyAmount() {
        val item = cardItemFor(target.copy(detail = "Transaksi berhasil, cek aplikasi"), "spending")
        assertNull(item.guess.amountIdr)
        assertEquals(GuessKind.SPENDING, item.guess.kind)
    }

    @Test
    fun sheetOpensOnThePickedKindAndDoesNotTimeOut() {
        compose.mainClock.autoAdvance = false
        var dismissed = false
        compose.setContent { PusatTheme { QuickCard(cardItemFor(target, "transfer"), 0, onSave = {}, onDismiss = { dismissed = true }, timeoutMs = null) } }
        compose.mainClock.advanceTimeBy(CARD_TIMEOUT_MS + 1_000)
        compose.onNodeWithText("Pindah dompet").assertIsSelected()
        compose.onNodeWithText("Pembayaran").assertIsNotSelected()
        assertEquals(false, dismissed)
    }

    @Test
    fun transferIsOneRowFromTo() {
        val tx = TransactionDto(1, "2026-12-12T11:27:00Z", "BRImo", "out", 20250, "Top Up ShopeePay", null, "transfer",
            source = "notification", toWallet = "ShopeePay", toAmountIdr = 19500)
        compose.setContent { PusatTheme { TransactionRow(tx) {} } }
        compose.onNodeWithText("BRImo → ShopeePay", substring = true).assertExists()
    }
}
