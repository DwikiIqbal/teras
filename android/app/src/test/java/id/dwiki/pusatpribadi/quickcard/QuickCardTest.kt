package id.dwiki.pusatpribadi.quickcard

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.capture.Guess
import id.dwiki.pusatpribadi.capture.GuessKind
import androidx.compose.runtime.CompositionLocalProvider
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
class QuickCardTest {
    @get:Rule
    val rule = createComposeRule()

    private fun item(kind: GuessKind = GuessKind.SPENDING, amount: Long? = 25000, target: String? = null, key: String = "k") =
        CardItem("id.dana", key, 1L, "Asia/Jakarta", "DANA", Guess(amount, kind, target, "Kamu telah membayar Rp25.000"))

    @Test
    fun queueShowsOneAtATime() {
        val q = CardQueue()
        q.offer(item(key = "a")); q.offer(item(key = "b"))
        assertEquals("a", q.current.value?.key)
        assertEquals(1, q.extra.value)
        q.resolve(q.current.value!!)
        assertEquals("b", q.current.value?.key)
        assertEquals(0, q.extra.value)
        q.resolve(q.current.value!!)
        assertNull(q.current.value)
    }

    @Test
    fun amountInputParsing() {
        assertEquals(50000L, parseAmountInput("50rb"))
        assertEquals(50000L, parseAmountInput("50.000"))
        assertEquals(1500000L, parseAmountInput("1,5jt"))
        assertEquals(15000L, parseAmountInput("15k"))
        assertNull(parseAmountInput("abc"))
    }

    @Test
    fun saveSendsChosenKindCategoryAndNote() {
        var picked: ChoicePick? = null
        rule.setContent { QuickCard(item(), extra = 0, onSave = { picked = it }, onDismiss = {}) }
        rule.onNodeWithText("Pembayaran").assertIsSelected()
        rule.onNodeWithText("Makan").performClick()
        rule.onNodeWithTag("note").performTextInput("nasi padang")
        rule.onNodeWithText("Simpan").performClick()
        assertEquals(ChoicePick("spending", "nasi padang", "Makan", null, 25000), picked)
    }

    @Test
    fun transferShowsWalletPickerAndHidesCategories() {
        var picked: ChoicePick? = null
        rule.setContent {
            QuickCard(item(GuessKind.TRANSFER, target = "Jago"), extra = 2, onSave = { picked = it }, onDismiss = {})
        }
        rule.onNodeWithText("Pindah dompet").assertIsSelected()
        rule.onNodeWithText("ke Jago").assertExists()
        rule.onNodeWithText("Makan").assertDoesNotExist()
        rule.onNodeWithText("+2").assertExists()
        rule.onNodeWithText("Simpan").performClick()
        assertEquals("transfer", picked?.kind)
        assertEquals("Jago", picked?.targetWallet)
    }

    @Test
    fun amountLessCardNeedsAnAmount() {
        var picked: ChoicePick? = null
        rule.setContent { QuickCard(item(GuessKind.INCOME, amount = null), 0, onSave = { picked = it }, onDismiss = {}) }
        rule.onNodeWithText("Simpan").assertIsNotEnabled()
        rule.onNodeWithTag("amount").performTextInput("50rb")
        rule.onNodeWithText("Simpan").assertIsEnabled().performClick()
        assertEquals(50000L, picked?.amountIdr)
    }

    @Test
    fun idleCardDismissesAfter30Seconds() {
        var dismissed = false
        rule.mainClock.autoAdvance = false
        rule.setContent { QuickCard(item(), 0, onSave = {}, onDismiss = { dismissed = true }) }
        rule.mainClock.advanceTimeBy(29_000)
        assertTrue(!dismissed)
        rule.mainClock.advanceTimeBy(2_000)
        assertTrue(dismissed)
    }

    @Test
    fun typingANoteKeepsTheCardOpen() {
        var dismissed = false
        rule.setContent { QuickCard(item(), 0, onSave = {}, onDismiss = { dismissed = true }) }
        rule.onNodeWithTag("note").performTextInput("x")
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(31_000)
        assertTrue(!dismissed)
    }

    private val gopay = id.dwiki.pusatpribadi.capture.CapturedNotification("k", "com.gojek.gopay", "Transfer berhasil",
        "Rp16.000 udah dikirim ke BANK JAGO DWIKI IQBAL KHADAFI.", null, 1L, "Asia/Jakarta")

    @Test
    fun cardOnlyWithPermissionAndSwitchOn() {
        assertNull(shouldShowCard(overlayGranted = false, enabled = true, captured = gopay))
        assertNull(shouldShowCard(overlayGranted = true, enabled = false, captured = gopay))
        val item = shouldShowCard(overlayGranted = true, enabled = true, captured = gopay)!!
        assertEquals("GoPay", item.walletLabel)
        assertEquals(GuessKind.TRANSFER, item.guess.kind)
    }

    @Test
    fun resolvingTheSameCardTwiceKeepsTheNextOne() {
        val q = CardQueue()
        val a = item(key = "a")
        q.offer(a); q.offer(item(key = "b"))
        q.resolve(a); q.resolve(a)
        assertEquals("b", q.current.value?.key)
    }

    @Test
    fun directReplyAnswerDropsThatCardOnly() {
        val q = CardQueue()
        val a = item(key = "a")
        q.offer(a); q.offer(item(key = "b"))
        q.drop(a.pkg, "a")
        assertEquals("b", q.current.value?.key)
        assertEquals(0, q.extra.value)
    }

    @Test
    fun outgoingTransferNeedsATargetWallet() {
        rule.setContent { QuickCard(item(GuessKind.TRANSFER, target = null), 0, onSave = {}, onDismiss = {}) }
        rule.onNodeWithText("Simpan").assertIsNotEnabled()
        rule.onNodeWithText("ke Jago").performClick()
        rule.onNodeWithText("Simpan").assertIsEnabled()
    }

    @Test
    fun incomingTransferSavesWithoutTarget() {
        var picked: ChoicePick? = null
        val jago = CardItem("com.jago.digitalBanking", "j", 1L, "Asia/Jakarta", "Jago",
            Guess(16000, GuessKind.TRANSFER, "Jago", "Rp16.000 masuk dari GOPAY"))
        rule.setContent { QuickCard(jago, 0, onSave = { picked = it }, onDismiss = {}) }
        rule.onNodeWithText("Simpan").assertIsEnabled().performClick()
        assertEquals("transfer", picked?.kind)
        assertNull(picked?.targetWallet)
    }

    @Test
    fun switchingKindSwapsRowsAndKeepsSelection() {
        rule.setContent { PusatTheme { QuickCard(item(), extra = 2, onSave = {}, onDismiss = {}) } }
        rule.onNodeWithText("+2").assertExists()
        rule.onNodeWithText("Pindah dompet").performClick()
        rule.onNodeWithText("Pindah dompet").assertIsSelected()
        rule.onNodeWithText("ke BRImo").assertExists()
        rule.onNodeWithText("Makan").assertDoesNotExist()
    }

    @Test
    fun reducedMotionRendersAmountAndFormImmediately() {
        var picked: ChoicePick? = null
        rule.mainClock.autoAdvance = false
        rule.setContent { CompositionLocalProvider(LocalReducedMotion provides true) { PusatTheme {
            QuickCard(item(), extra = 0, onSave = { picked = it }, onDismiss = {}) } } }
        rule.onNodeWithTag("amount_display").assertTextEquals("Rp25.000")
        rule.onNodeWithText("Simpan").assertIsDisplayed().performClick()
        assertEquals("spending", picked?.kind)
    }

    @Test
    fun overlayLetsTouchesOutsideReachTheAppBelow() {
        val f = overlayFlags()
        assertTrue((f and android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL) != 0)
    }
}
