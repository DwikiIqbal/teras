package id.dwiki.pusatpribadi.quickcard

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.capture.Guess
import id.dwiki.pusatpribadi.capture.GuessKind
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.settings.QuickCardStyle
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
class QuickCardHostTest {
    @get:Rule
    val rule = createComposeRule()

    private fun item(kind: GuessKind = GuessKind.SPENDING, amount: Long? = 25000, target: String? = null, key: String = "k") =
        CardItem("id.dana", key, 1L, "Asia/Jakarta", "DANA", Guess(amount, kind, target, "Kamu telah membayar Rp25.000"))

    @Test
    fun pillOpensIntoFullCardAndSaves() {
        var saved: ChoicePick? = null
        rule.setContent { PusatTheme { QuickCardHost(item(), 0, QuickCardStyle.Pil, onSave = { _, p -> saved = p }, onDismiss = {}, onExited = {}) } }
        rule.onNodeWithTag("quick-pill").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Makan").performClick()
        rule.onNodeWithText("Simpan").performClick()
        assertEquals("spending", saved?.kind)
    }

    @Test
    fun reducedMotionPillStillOpensImmediately() {
        rule.setContent { CompositionLocalProvider(LocalReducedMotion provides true) { PusatTheme {
            QuickCardHost(item(), 0, QuickCardStyle.Pil, onSave = { _, _ -> }, onDismiss = {}, onExited = {}) } } }
        rule.onNodeWithTag("quick-pill").performClick()
        rule.onNodeWithText("Simpan").assertExists()
    }

    @Test
    fun swipeUpDismisses() {
        var dismissed: CardItem? = null
        rule.setContent { PusatTheme { QuickCardHost(item(), 0, QuickCardStyle.Penuh, onSave = { _, _ -> }, onDismiss = { dismissed = it }, onExited = {}) } }
        rule.onNodeWithText("Simpan").performTouchInput { swipeUp(startY = centerY, endY = centerY - 400f) }
        rule.waitForIdle()
        assertEquals("k", dismissed?.key)
    }

    /** The overlay window wraps its content, so a size that springs frame by frame resizes the window every frame (jank). */
    @Test
    fun pillMorphJumpsToFinalSizeInsteadOfGrowingEveryFrame() {
        rule.setContent { PusatTheme { Box(Modifier.testTag("host")) {
            QuickCardHost(item(), 0, QuickCardStyle.Pil, onSave = { _, _ -> }, onDismiss = {}, onExited = {}, timeoutMs = null) } } }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("quick-pill").performClick()
        // A few frames for the window to widen before the morph starts, then the card's first frame.
        repeat(5) { rule.mainClock.advanceTimeByFrame() }
        val early = rule.onNodeWithTag("host").fetchSemanticsNode().size
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        val settled = rule.onNodeWithTag("host").fetchSemanticsNode().size
        assertEquals(settled, early)
    }

    /** The overlay window is centered (gravity CENTER_HORIZONTAL); the morph must start where the pill was, not jump left. */
    @Test
    fun morphStartsWherePillWasInsteadOfJumping() {
        rule.setContent { PusatTheme { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            QuickCardHost(item(), 0, QuickCardStyle.Pil, onSave = { _, _ -> }, onDismiss = {}, onExited = {}, timeoutMs = null) } } }
        rule.waitForIdle()
        val before = rule.onNodeWithTag("quick-pill").fetchSemanticsNode().boundsInRoot.left
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("quick-pill").performClick()
        repeat(4) {
            rule.mainClock.advanceTimeByFrame()
            val pill = rule.onAllNodesWithTag("quick-pill").fetchSemanticsNodes().firstOrNull() ?: return@repeat
            assertEquals("frame $it", before, pill.boundsInRoot.left, 2f)
        }
    }

    /** Switching kind changes the card height; it must change in one step, not resize the overlay window every frame. */
    @Test
    fun switchingKindResizesCardInOneStep() {
        rule.setContent { PusatTheme { Box(Modifier.testTag("host")) {
            QuickCardHost(item(), 0, QuickCardStyle.Penuh, onSave = { _, _ -> }, onDismiss = {}, onExited = {}, timeoutMs = null) } } }
        rule.waitForIdle()
        val before = rule.onNodeWithTag("host").fetchSemanticsNode().size
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Pindah dompet").performClick()
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        val early = rule.onNodeWithTag("host").fetchSemanticsNode().size
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        val settled = rule.onNodeWithTag("host").fetchSemanticsNode().size
        assertNotEquals("fixture must change height", before, settled)
        assertEquals(settled, early)
    }

    @Test
    fun reportsExpandWhenPillOpensSoTheWindowCanGoFullWidth() {
        var expands = 0
        rule.setContent { PusatTheme {
            QuickCardHost(item(), 0, QuickCardStyle.Pil, onSave = { _, _ -> }, onDismiss = {}, onExited = {}, onExpand = { expands++ }) } }
        rule.waitForIdle()
        assertEquals(0, expands)
        rule.onNodeWithTag("quick-pill").performClick()
        rule.waitForIdle()
        assertEquals(1, expands)
    }

    @Test
    fun fullStyleReportsExpandRightAway() {
        var expands = 0
        rule.setContent { PusatTheme {
            QuickCardHost(item(), 0, QuickCardStyle.Penuh, onSave = { _, _ -> }, onDismiss = {}, onExited = {}, onExpand = { expands++ }) } }
        rule.waitForIdle()
        assertEquals(1, expands)
    }

    @Test
    fun nullItemReportsExitedOnce() {
        var exited = 0
        var current by mutableStateOf<CardItem?>(item())
        rule.setContent { PusatTheme { QuickCardHost(current, 0, QuickCardStyle.Penuh, onSave = { _, _ -> }, onDismiss = {}, onExited = { exited++ }) } }
        current = null
        rule.waitForIdle()
        assertEquals(1, exited)
    }
}
