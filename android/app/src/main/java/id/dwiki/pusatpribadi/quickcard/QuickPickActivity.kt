package id.dwiki.pusatpribadi.quickcard

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import id.dwiki.pusatpribadi.PusatApp
import id.dwiki.pusatpribadi.capture.DirectReplyNotifier
import id.dwiki.pusatpribadi.capture.Guess
import id.dwiki.pusatpribadi.capture.GuessKind
import id.dwiki.pusatpribadi.capture.QuickGuess
import id.dwiki.pusatpribadi.capture.QuickNoteTarget
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import id.dwiki.pusatpribadi.ui.theme.ThemeMode
import id.dwiki.pusatpribadi.ui.theme.resolveDarkTheme

/** The money notification's own pick ("Pengeluaran" / "Pemasukan" / "Transfer"), pre-filled from its text. */
fun cardItemFor(target: QuickNoteTarget, kind: String): CardItem {
    val picked = when (kind) {
        "income" -> GuessKind.INCOME
        "transfer" -> GuessKind.TRANSFER
        else -> GuessKind.SPENDING
    }
    val guess = QuickGuess.guess(target.pkg, "", target.detail, target.detail)
        ?.copy(kind = picked)
        ?: Guess(null, picked, null, target.detail.ifBlank { target.summary })
    val wallet = QuickGuess.WALLET_BY_PACKAGE[target.pkg] ?: target.pkg
    return CardItem(target.pkg, target.key, target.postedAtEpochMs, target.zoneId, wallet, guess)
}

/**
 * A small sheet over whatever is on screen, opened from a button on the money notification. Saving queues the
 * choice like the floating card does (sent on the next sync) and clears the notification.
 */
class QuickPickActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val target = QuickNoteTarget.fromIntent(intent)
        val kind = intent.getStringExtra(EXTRA_KIND)
        if (target == null || kind == null) {
            finish()
            return
        }
        val container = (application as PusatApp).container
        val item = cardItemFor(target, kind)
        val notifId = DirectReplyNotifier.notificationId(target.pkg, target.key, target.postedAtEpochMs)
        setContent {
            val modeId by remember { container.settings.themeMode }.collectAsState("system")
            PusatTheme(darkTheme = resolveDarkTheme(ThemeMode.fromId(modeId))) {
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))
                        .clickable(remember { MutableInteractionSource() }, null) { finish() },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Box(Modifier.imePadding().clickable(remember { MutableInteractionSource() }, null) {}) {
                        QuickCard(item, 0, timeoutMs = null, onDismiss = { finish() }, onSave = { pick ->
                            container.quickCard.record(item, pick)
                            container.directReplyNotifier.cancel(notifId)
                            finish()
                        })
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_KIND = "id.dwiki.pusatpribadi.extra.PICK_KIND"
    }
}
