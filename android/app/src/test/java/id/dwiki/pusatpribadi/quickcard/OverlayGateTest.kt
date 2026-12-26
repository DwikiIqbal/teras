package id.dwiki.pusatpribadi.quickcard

import id.dwiki.pusatpribadi.capture.Guess
import id.dwiki.pusatpribadi.capture.GuessKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayGateTest {
    private fun card(k: String) = CardItem("id.dana", k, 1L, "Asia/Jakarta", "DANA", Guess(1000, GuessKind.INCOME, null, "x"))

    @Test fun detachesOnlyAfterExitFinishes() {
        val g = OverlayGate()
        g.onItem(card("a")); assertTrue(g.attached.value)
        g.onItem(null); assertTrue(g.attached.value)
        g.onExited(); assertFalse(g.attached.value)
    }

    @Test fun newCardDuringExitKeepsWindow() {
        val g = OverlayGate()
        g.onItem(card("a")); g.onItem(null)
        g.onItem(card("b"))
        g.onExited()               // late callback from a's exit
        assertTrue(g.attached.value)
    }
}
