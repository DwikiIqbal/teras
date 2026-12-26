package id.dwiki.pusatpribadi.quickcard

import android.content.Context
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import id.dwiki.pusatpribadi.capture.CapturedNotification
import id.dwiki.pusatpribadi.capture.QuickGuess
import id.dwiki.pusatpribadi.data.local.PendingChoiceDao
import id.dwiki.pusatpribadi.data.local.PendingChoiceEntity
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.components.isSystemReducedMotion
import id.dwiki.pusatpribadi.ui.settings.QuickCardStyle
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import id.dwiki.pusatpribadi.ui.theme.ThemeMode
import id.dwiki.pusatpribadi.ui.theme.resolveDarkTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** Card instead of the Direct Reply notification only when the owner allowed it and the text looks like money. */
fun shouldShowCard(overlayGranted: Boolean, enabled: Boolean, captured: CapturedNotification): CardItem? {
    if (!overlayGranted || !enabled) return null
    val guess = QuickGuess.guess(captured.pkg, captured.title, captured.text, captured.bigText) ?: return null
    val wallet = QuickGuess.WALLET_BY_PACKAGE[captured.pkg] ?: captured.pkg
    return CardItem(captured.pkg, captured.key, captured.postedAtEpochMs, captured.zoneId, wallet, guess)
}

/**
 * Touches outside the card go to the app below (NOT_TOUCH_MODAL); the window stays focusable so the note field can
 * open the keyboard.
 */
fun overlayFlags(): Int = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL

/**
 * Whether the overlay window should be attached: as soon as a card shows, and until the card's exit animation has
 * finished after the queue empties. A late exit callback for an old card is ignored while a new card is showing.
 */
class OverlayGate {
    private var item: CardItem? = null
    private val _attached = MutableStateFlow(false)
    val attached: StateFlow<Boolean> = _attached.asStateFlow()

    fun onItem(item: CardItem?) {
        this.item = item
        if (item != null) _attached.value = true
    }

    fun onExited() {
        if (item == null) _attached.value = false
    }

    /** The window could not be shown at all: forget the card so the next one attaches again. */
    fun detach() {
        item = null
        _attached.value = false
    }
}

/** Draws the quick card over other apps (TYPE_APPLICATION_OVERLAY) while a card shows or is still exiting. */
class QuickCardController(
    private val context: Context,
    val queue: CardQueue,
    private val choices: PendingChoiceDao,
    private val enqueueSync: () -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
    private val themeMode: () -> Flow<String> = { flowOf("system") },
    private val quickCardStyle: () -> Flow<String> = { flowOf("pil") },
    private val reduceMotion: () -> Flow<Boolean> = { flowOf(false) },
    /** The owner answered on the card: the twin Direct Reply notification is no longer needed. */
    private val onSaved: (CardItem) -> Unit = {},
) {
    private val gate = OverlayGate()
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var view: ComposeView? = null
    private var owner: OverlayOwner? = null
    private val wm get() = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    fun canDraw(): Boolean = Settings.canDrawOverlays(context)

    fun start() {
        main.launch { queue.current.collect { gate.onItem(it) } }
        main.launch { gate.attached.collect { attached -> if (attached) show() else hide() } }
    }

    // While only the pill shows, width is WRAP_CONTENT so the strips beside it don't swallow touches. Once the card
    // opens the window goes full width in one step (a wrap-content window is measured at the ~320dp dialog width, so
    // the card could not fill the screen). Height stays WRAP_CONTENT: never a full-screen window.
    private var fullWidth = false

    private fun params() = WindowManager.LayoutParams(
        if (fullWidth) WindowManager.LayoutParams.MATCH_PARENT else WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        overlayFlags(),
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL }

    private fun show() {
        if (view != null) return
        if (!canDraw()) {
            queue.clear()  // permission gone: drop the cards so new notifications fall back to Direct Reply
            gate.detach()
            return
        }
        val o = OverlayOwner().also { it.start() }
        val v = ComposeView(context).apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setContent {
                val modeId by remember { themeMode() }.collectAsState("system")
                val styleId by remember { quickCardStyle() }.collectAsState("pil")
                val reduceMotionSetting by remember { reduceMotion() }.collectAsState(false)
                val reducedMotion = isSystemReducedMotion(context) || reduceMotionSetting
                CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
                    PusatTheme(darkTheme = resolveDarkTheme(ThemeMode.fromId(modeId))) {
                        val item by queue.current.collectAsState()
                        val extra by queue.extra.collectAsState()
                        // Clears status bar / punch-hole camera; keeps rendering while item == null so the exit can play.
                        Box(Modifier.statusBarsPadding().padding(top = 12.dp)) {
                            QuickCardHost(item, extra, QuickCardStyle.fromId(styleId), onSave = ::save,
                                onDismiss = queue::resolve, onExited = ::onExited, onExpand = ::expand)
                        }
                    }
                }
            }
        }
        if (runCatching { wm.addView(v, params()) }.isFailure) {
            o.stop()
            queue.clear()
            gate.detach()
            return
        }
        view = v
        owner = o
    }

    private fun hide() {
        view?.let { runCatching { wm.removeView(it) } }
        owner?.stop()
        view = null
        owner = null
        fullWidth = false
    }

    /** Card is opening: widen the window once, before the morph, so it never resizes frame by frame. */
    private fun expand() {
        if (fullWidth) return
        fullWidth = true
        view?.let { v -> runCatching { wm.updateViewLayout(v, params()) } }
    }

    /** Syncs the gate with the queue first, so an exit reported before the collector caught up still detaches. */
    private fun onExited() {
        gate.onItem(queue.current.value)
        gate.onExited()
    }

    private fun save(item: CardItem, pick: ChoicePick) {
        queue.resolve(item)
        record(item, pick)
        onSaved(item)
    }

    /** Queues the pick for the server (latest pick per notification wins) and asks for a sync soon. */
    fun record(item: CardItem, pick: ChoicePick) {
        io.launch {
            choices.upsert(PendingChoiceEntity(pkg = item.pkg, key = item.key, postedAtEpochMs = item.postedAtEpochMs,
                zoneId = item.zoneId, kind = pick.kind, note = pick.note, category = pick.category,
                targetWallet = pick.targetWallet, amountIdr = pick.amountIdr, createdAtEpochMs = now()))
            enqueueSync()
        }
    }
}

private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

    fun start() {
        saved.performRestore(null)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun stop() = registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
}
