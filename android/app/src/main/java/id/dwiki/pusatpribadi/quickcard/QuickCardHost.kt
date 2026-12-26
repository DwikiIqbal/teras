package id.dwiki.pusatpribadi.quickcard

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import id.dwiki.pusatpribadi.capture.GuessKind
import id.dwiki.pusatpribadi.ui.components.AppIconWell
import id.dwiki.pusatpribadi.ui.components.LocalAnimatedVisibilityScope
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.components.LocalSharedTransitionScope
import id.dwiki.pusatpribadi.ui.components.RollingRupiah
import id.dwiki.pusatpribadi.ui.components.TerasMotion
import id.dwiki.pusatpribadi.ui.components.formatRupiah
import id.dwiki.pusatpribadi.ui.components.walletIconFor
import id.dwiki.pusatpribadi.ui.components.walletTint
import id.dwiki.pusatpribadi.ui.settings.QuickCardStyle
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val SHARED_CONTAINER = "qc-container"
private const val EXIT_MS = 240
private const val SWAP_EXIT_MS = 220
private const val FLING_DISMISS_PX_S = -1200f
private val SWIPE_THRESHOLD = 48.dp
private val MORPH_SHAPE = RoundedCornerShape(26.dp)

private enum class Entrance { None, Drop, Swap }

/**
 * Shows [item] as a pill or full card. A null [item] plays the exit, then calls [onExited] once (immediately under
 * reduced motion); a new [CardItem.key] slides the old card out left while the new one springs in from the right.
 * Save/dismiss callbacks fire on tap/swipe threshold and never wait for an animation.
 */
@Composable
fun QuickCardHost(
    item: CardItem?,
    extra: Int,
    style: QuickCardStyle,
    onSave: (CardItem, ChoicePick) -> Unit,
    onDismiss: (CardItem) -> Unit,
    onExited: () -> Unit,
    timeoutMs: Long? = CARD_TIMEOUT_MS,
    swipeEnabled: Boolean = true,
    onExpand: () -> Unit = {},
) {
    val expand by rememberUpdatedState(onExpand)
    CompositionLocalProvider(LocalOnExpand provides { expand() }) {
        HostContent(item, extra, style, onSave, onDismiss, onExited, timeoutMs, swipeEnabled)
    }
}

/**
 * Called when the full card is about to show (Penuh: on arrival; Pil: on the tap that opens it), so the overlay
 * window can switch to full width once, before the morph starts, instead of resizing on every frame.
 */
private val LocalOnExpand = staticCompositionLocalOf<() -> Unit> { {} }

@Composable
private fun HostContent(
    item: CardItem?,
    extra: Int,
    style: QuickCardStyle,
    onSave: (CardItem, ChoicePick) -> Unit,
    onDismiss: (CardItem) -> Unit,
    onExited: () -> Unit,
    timeoutMs: Long?,
    swipeEnabled: Boolean,
) {
    val reduced = LocalReducedMotion.current
    val transition = updateTransition(item, label = "qc-host")
    val exited by rememberUpdatedState(onExited)
    var hadItem by remember { mutableStateOf(false) }
    LaunchedEffect(item == null) {
        if (item != null) { hadItem = true; return@LaunchedEffect }
        if (!hadItem) return@LaunchedEffect
        if (!reduced) snapshotFlow { transition.currentState == null }.first { it }
        hadItem = false
        exited()
    }

    if (reduced) {
        item?.let { key(it.key) { HostBody(it, extra, style, Entrance.None, onSave, onDismiss, timeoutMs, swipeEnabled) } }
        return
    }
    transition.AnimatedContent(
        contentAlignment = Alignment.TopCenter,
        contentKey = { it?.key },
        transitionSpec = {
            val from = initialState
            when {
                targetState == null -> EnterTransition.None togetherWith
                    (slideOutVertically(tween(EXIT_MS, easing = FastOutLinearInEasing)) { -it } +
                        fadeOut(tween(EXIT_MS, easing = FastOutLinearInEasing))) using
                    SizeTransform(clip = false) { _, _ -> snap(EXIT_MS) }
                from == null -> EnterTransition.None togetherWith fadeOut(snap())
                // The new card runs its own spring entrance (so a drag can cancel it); here only the old one leaves.
                else -> EnterTransition.None togetherWith
                    (slideOutHorizontally(tween(SWAP_EXIT_MS, easing = FastOutLinearInEasing)) { -it } +
                        fadeOut(tween(SWAP_EXIT_MS, easing = FastOutLinearInEasing))) using
                    SizeTransform(clip = false) { _, _ -> TerasMotion.gentleSpring() }
            }
        },
    ) { current ->
        if (current != null) {
            val entrance = remember {
                val shown = transition.currentState
                if (shown != null && shown.key != current.key) Entrance.Swap else Entrance.Drop
            }
            HostBody(current, extra, style, entrance, onSave, onDismiss, timeoutMs, swipeEnabled)
        }
    }
}

/** One card's entrance, swipe-to-dismiss and style (pill morph or full card). */
@Composable
private fun HostBody(
    item: CardItem,
    extra: Int,
    style: QuickCardStyle,
    entrance: Entrance,
    onSave: (CardItem, ChoicePick) -> Unit,
    onDismiss: (CardItem) -> Unit,
    timeoutMs: Long?,
    swipeEnabled: Boolean,
) {
    val reduced = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    val enter = remember { Animatable(if (reduced || entrance == Entrance.None) 1f else 0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var swiped by remember { mutableStateOf(false) }
    val settle = remember { arrayOfNulls<Job>(1) }
    val thresholdPx = with(LocalDensity.current) { SWIPE_THRESHOLD.toPx() }
    val pil = style == QuickCardStyle.Pil

    LaunchedEffect(Unit) {
        if (enter.value < 1f) {
            enter.animateTo(1f, if (entrance == Entrance.Drop && pil) TerasMotion.SnappySpring else TerasMotion.GentleSpring)
        }
    }

    val dragModifier = if (swipeEnabled) {
        Modifier.draggable(
            state = rememberDraggableState { d ->
                // Downward pull is resisted; upward follows the finger.
                dragY += if (dragY + d > 0f) d * 0.3f else d
            },
            orientation = Orientation.Vertical,
            enabled = !swiped,
            onDragStarted = {
                settle[0]?.cancel()
                if (enter.value < 1f) scope.launch { enter.snapTo(1f) }  // cancels a running entrance
            },
            onDragStopped = { velocity ->
                val out = dragY < -thresholdPx || velocity < FLING_DISMISS_PX_S
                if (out) {
                    swiped = true
                    onDismiss(item)
                    // Keep dragY frozen so AnimatedContent's slideOutVertically plays without a double shift.
                } else {
                    settle[0] = scope.launch {
                        if (reduced) { dragY = 0f; return@launch }
                        animate(dragY, 0f, velocity, TerasMotion.snappySpring()) { v, _ -> dragY = v }
                    }
                }
            },
        )
    } else {
        Modifier
    }

    Box(
        Modifier
            .graphicsLayer {
                val p = enter.value
                val h = size.height
                var a = p.coerceIn(0f, 1f)
                when (entrance) {
                    Entrance.Swap -> translationX = (1f - p) * size.width
                    Entrance.Drop -> {
                        translationY = (1f - p) * -h
                        if (pil) {
                            val s = 0.6f + 0.4f * p
                            scaleX = s; scaleY = s
                            transformOrigin = TransformOrigin(0.5f, 0f)
                        }
                    }
                    Entrance.None -> Unit
                }
                translationY += dragY
                if (dragY < 0f && h > 0f) a *= (1f + dragY / h).coerceIn(0f, 1f)
                alpha = a
            }
            .then(dragModifier),
    ) {
        val onExpand = LocalOnExpand.current
        if (style == QuickCardStyle.Penuh) LaunchedEffect(Unit) { onExpand() }
        when (style) {
            QuickCardStyle.Penuh -> QuickCard(item, extra, onSave = { onSave(item, it) }, onDismiss = { onDismiss(item) },
                timeoutMs = timeoutMs, modifier = Modifier.padding(12.dp))
            QuickCardStyle.Pil -> PillMorph(item, extra, onSave, onDismiss, timeoutMs)
        }
    }
}

/** Pill that morphs into the full card on tap (shared bounds + shared logo/amount); times out untouched. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun PillMorph(
    item: CardItem,
    extra: Int,
    onSave: (CardItem, ChoicePick) -> Unit,
    onDismiss: (CardItem) -> Unit,
    timeoutMs: Long?,
) {
    var open by remember { mutableStateOf(false) }
    // Tap first widens the overlay window and lays the pill out centered across the full width (so it stays put
    // on screen); the morph starts a couple of frames later, once the window is wide. Opening in the same frame
    // made the shared bounds start from the left edge, so the pill visibly jumped before growing.
    var wide by remember { mutableStateOf(false) }
    val onExpand = LocalOnExpand.current
    val openCard = { onExpand(); wide = true }
    LaunchedEffect(wide) {
        if (wide && !open) {
            withFrameNanos { }
            withFrameNanos { }
            open = true
        }
    }
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(open, timeoutMs) {
        if (!open && timeoutMs != null) {
            delay(timeoutMs)
            currentOnDismiss(item)
        }
    }
    val card: @Composable (Modifier) -> Unit = { m ->
        QuickCard(item, extra, onSave = { onSave(item, it) }, onDismiss = { onDismiss(item) }, timeoutMs = timeoutMs,
            modifier = m, header = { CardHeader(item) }, amountModifier = Modifier.qcSharedElement(SHARED_AMOUNT))
    }
    if (LocalReducedMotion.current) {
        if (open) card(Modifier.padding(12.dp))
        else QuickPill(item, extra, onOpen = { onExpand(); open = true }, modifier = Modifier.padding(12.dp))
        return
    }
    val span = if (wide) Modifier.fillMaxWidth() else Modifier
    SharedTransitionLayout(span) {
        AnimatedContent(
            targetState = open,
            contentAlignment = Alignment.TopCenter,
            transitionSpec = {
                (fadeIn(TerasMotion.GentleSpring) togetherWith fadeOut(tween(160, easing = FastOutLinearInEasing))) using
                    // Snap the container (and so the wrap-content overlay window) to the card size in one step;
                    // sharedBounds still springs the visible shape from pill to card inside it. A size that grows
                    // frame by frame would resize the window every frame, which is what made the morph stutter.
                    SizeTransform(clip = false) { _, _ -> snap() }
            },
            label = "qc-morph",
        ) { isOpen ->
            CompositionLocalProvider(
                LocalSharedTransitionScope provides this@SharedTransitionLayout,
                LocalAnimatedVisibilityScope provides this@AnimatedContent,
            ) {
                val container = Modifier.padding(12.dp).qcSharedBounds()
                Box(span, contentAlignment = Alignment.TopCenter) {
                    if (isOpen) card(container)
                    else QuickPill(item, extra, onOpen = openCard, modifier = container)
                }
            }
        }
    }
}

@Composable
private fun CardHeader(item: CardItem) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppIconWell(walletIconFor(item.walletLabel), Modifier.qcSharedElement(SHARED_LOGO).clip(CircleShape),
            size = 34.dp, background = walletTint(item.walletLabel), tint = Color.White)
        Column(Modifier.padding(start = 10.dp)) {
            Text(item.walletLabel, style = MaterialTheme.typography.labelLarge, color = PusatColors.textInk)
            Text("baru saja", style = MaterialTheme.typography.labelSmall, color = PusatColors.textMuted)
        }
    }
}

/** Dark capsule: wallet well, rolling amount and the "+N" queue badge. */
@Composable
internal fun QuickPill(item: CardItem, extra: Int, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val income = item.guess.kind == GuessKind.INCOME
    Surface(
        modifier = modifier,
        shape = MORPH_SHAPE,
        color = PusatColors.bgHero,
        shadowElevation = 8.dp,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
    ) {
        Row(
            modifier = Modifier
                .height(52.dp)
                .clickable(onClickLabel = "Buka kartu", onClick = onOpen)
                .testTag("quick-pill")
                .padding(start = 9.dp, end = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AppIconWell(walletIconFor(item.walletLabel), Modifier.qcSharedElement(SHARED_LOGO).clip(CircleShape),
                size = 34.dp, background = walletTint(item.walletLabel), tint = Color.White)
            val amount = item.guess.amountIdr
            if (amount != null) {
                RollingRupiah(amount, MaterialTheme.typography.titleMedium,
                    color = if (income) lerp(PusatColors.statusOk, Color.White, 0.35f) else PusatColors.textOnHero,
                    modifier = Modifier.qcSharedElement(SHARED_AMOUNT),
                    format = { v -> (if (income) "+" else "") + formatRupiah(v) })
            } else {
                Text(item.walletLabel, style = MaterialTheme.typography.titleMedium, color = PusatColors.textOnHero)
            }
            ExtraBadge(extra, color = PusatColors.orangeTint)
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
private fun Modifier.qcSharedElement(key: String): Modifier = composed {
    val shared = LocalSharedTransitionScope.current ?: return@composed Modifier
    val visibility = LocalAnimatedVisibilityScope.current ?: return@composed Modifier
    with(shared) {
        Modifier.sharedElement(rememberSharedContentState(key), visibility,
            boundsTransform = { _, _ -> TerasMotion.cardMorphSpring() })
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
private fun Modifier.qcSharedBounds(): Modifier = composed {
    val shared = LocalSharedTransitionScope.current ?: return@composed Modifier
    val visibility = LocalAnimatedVisibilityScope.current ?: return@composed Modifier
    with(shared) {
        Modifier.sharedBounds(rememberSharedContentState(SHARED_CONTAINER), visibility,
            boundsTransform = { _, _ -> TerasMotion.cardMorphSpring() },
            clipInOverlayDuringTransition = OverlayClip(MORPH_SHAPE))
    }
}
