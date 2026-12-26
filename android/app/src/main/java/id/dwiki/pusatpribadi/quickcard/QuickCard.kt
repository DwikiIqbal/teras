package id.dwiki.pusatpribadi.quickcard

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import id.dwiki.pusatpribadi.ui.components.AppIconWell
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.components.RollingRupiah
import id.dwiki.pusatpribadi.ui.components.StaggerItem
import id.dwiki.pusatpribadi.ui.components.TerasMotion
import id.dwiki.pusatpribadi.ui.components.walletIconFor
import id.dwiki.pusatpribadi.ui.components.walletTint
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import id.dwiki.pusatpribadi.capture.Guess
import id.dwiki.pusatpribadi.capture.GuessKind
import id.dwiki.pusatpribadi.ui.components.formatRupiah
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** One money notification waiting on the card. */
data class CardItem(
    val pkg: String,
    val key: String,
    val postedAtEpochMs: Long,
    val zoneId: String,
    val walletLabel: String,
    val guess: Guess,
)

/** What the owner saved: kind is income | spending | transfer. */
data class ChoicePick(
    val kind: String,
    val note: String?,
    val category: String?,
    val targetWallet: String?,
    val amountIdr: Long?,
)

/** One card at a time; later notifications wait behind it (spec §5). */
class CardQueue {
    private val items = MutableStateFlow<List<CardItem>>(emptyList())
    private val _current = MutableStateFlow<CardItem?>(null)
    private val _extra = MutableStateFlow(0)
    val current: StateFlow<CardItem?> = _current.asStateFlow()
    val extra: StateFlow<Int> = _extra.asStateFlow()

    fun offer(item: CardItem) = publish { it + item }
    /** Removes [item] only if it is still the shown card, so a double tap or a timeout race can't skip the next. */
    fun resolve(item: CardItem) = publish { l -> if (l.firstOrNull() == item) l.drop(1) else l }
    fun clear() = publish { emptyList() }
    /** Answered through Direct Reply instead: drop that notification's card wherever it waits. */
    fun drop(pkg: String, key: String) = publish { l -> l.filterNot { it.pkg == pkg && it.key == key } }

    @Synchronized
    private fun publish(change: (List<CardItem>) -> List<CardItem>) {
        items.update(change)
        _current.value = items.value.firstOrNull()
        _extra.value = (items.value.size - 1).coerceAtLeast(0)
    }
}

const val CARD_TIMEOUT_MS = 30_000L
private val CATEGORIES = listOf("Makan", "Kebutuhan", "Transport", "Hiburan", "Lainnya")
internal val OWN_WALLETS = listOf("BRImo", "Jago", "GoPay", "DANA", "ShopeePay", "JakOne", "Tunai")

/** "50rb", "50.000", "1,5jt", "15k" → rupiah; null when unreadable. */
fun parseAmountInput(s: String): Long? {
    val m = Regex("""^\s*(\d+(?:[.,]\d+)*)\s*(rb|ribu|k|jt|juta)?\s*$""", RegexOption.IGNORE_CASE).find(s) ?: return null
    val (num, unit) = m.destructured
    return when (unit.lowercase()) {
        "rb", "ribu", "k" -> num.replace(',', '.').toBigDecimalOrNull()?.multiply(1000.toBigDecimal())?.toLong()
        "jt", "juta" -> num.replace(',', '.').toBigDecimalOrNull()?.multiply(1_000_000.toBigDecimal())?.toLong()
        else -> num.replace(".", "").replace(",", "").toLongOrNull()
    }?.takeIf { it > 0 }
}

const val SHARED_LOGO = "qc-logo"
const val SHARED_AMOUNT = "qc-amount"

private class ChipSlot(val x: Int, val y: Int, val w: Int, val h: Int)

/** Kind chips with one orangeTint indicator that springs between the selected chip's measured bounds. */
@Composable
private fun KindChips(kind: String, onPick: (String) -> Unit) {
    val reduced = LocalReducedMotion.current
    val slots = remember { mutableStateMapOf<String, ChipSlot>() }
    val density = LocalDensity.current
    val pill = RoundedCornerShape(50)
    val pillHeight = 36.dp
    val pillHeightPx = with(density) { pillHeight.roundToPx() }
    Box {
        slots[kind]?.let { s ->
            val x = if (reduced) s.x else animateIntAsState(s.x, TerasMotion.snappySpring(), label = "chip-x").value
            val w = if (reduced) s.w else animateIntAsState(s.w, TerasMotion.snappySpring(), label = "chip-w").value
            Box(
                Modifier.offset { IntOffset(x, s.y) }
                    .size(with(density) { w.toDp() }, pillHeight)
                    .background(PusatColors.orangeTint, pill),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("income" to "Pemasukan", "spending" to "Pembayaran", "transfer" to "Pindah dompet").forEach { (k, label) ->
                val selected = kind == k
                // Outer box keeps the 48dp touch target; the visual pill (and indicator) are uniform 36dp centered.
                Box(
                    Modifier
                        .onGloballyPositioned { c ->
                            slots[k] = ChipSlot(
                                c.positionInParent().x.roundToInt(),
                                c.positionInParent().y.roundToInt() + (c.size.height - pillHeightPx) / 2,
                                c.size.width,
                                pillHeightPx,
                            )
                        }
                        .minimumInteractiveComponentSize()
                        .selectable(selected = selected, role = Role.RadioButton, onClick = { onPick(k) }),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .height(pillHeight)
                            .clip(pill)
                            .border(1.dp, PusatColors.grayStone.copy(alpha = 0.35f), pill)
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) PusatColors.textInk else PusatColors.textMuted,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** Fade + scale pop for a chip, staggered by [index]; instant under reduced motion. */
@Composable
private fun ChipPop(index: Int, content: @Composable () -> Unit) {
    if (LocalReducedMotion.current) { content(); return }
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(index.coerceIn(0, 7) * 24L)
        p.animateTo(1f, TerasMotion.SnappySpring)
    }
    Box(Modifier.graphicsLayer {
        alpha = p.value.coerceIn(0f, 1f)
        val s = 0.85f + 0.15f * p.value
        scaleX = s; scaleY = s
    }) { content() }
}

private val RowSwapExit = tween<Float>(durationMillis = 200, easing = FastOutLinearInEasing)

/** "+N" badge that pops in with a snappy scale; empty at 0. */
@Composable
internal fun ExtraBadge(extra: Int, color: Color = PusatColors.orangeDeep) {
    val badge: @Composable (Int) -> Unit = { n ->
        if (n > 0) Text("+$n", style = MaterialTheme.typography.labelMedium, color = color)
    }
    if (LocalReducedMotion.current) { badge(extra); return }
    AnimatedContent(
        targetState = extra,
        transitionSpec = {
            (scaleIn(TerasMotion.snappySpring(), initialScale = 0.5f) + fadeIn(TerasMotion.SnappySpring)) togetherWith
                (scaleOut(tween(160, easing = FastOutLinearInEasing), targetScale = 0.5f) +
                    fadeOut(tween(160, easing = FastOutLinearInEasing)))
        },
        label = "qc-extra",
    ) { badge(it) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickCard(item: CardItem, extra: Int, onSave: (ChoicePick) -> Unit, onDismiss: () -> Unit,
              timeoutMs: Long? = CARD_TIMEOUT_MS, modifier: Modifier = Modifier,
              header: @Composable (() -> Unit)? = null, amountModifier: Modifier = Modifier) {
    val reduced = LocalReducedMotion.current
    var kind by remember(item) {
        mutableStateOf(when (item.guess.kind) {
            GuessKind.INCOME -> "income"; GuessKind.SPENDING -> "spending"; GuessKind.TRANSFER -> "transfer"
        })
    }
    var note by remember(item) { mutableStateOf("") }
    var amountText by remember(item) { mutableStateOf("") }
    var category by remember(item) { mutableStateOf<String?>(null) }
    var target by remember(item) { mutableStateOf(item.guess.targetWallet) }
    var touched by remember(item) { mutableStateOf(false) }
    LaunchedEffect(item, touched) {
        if (!touched && timeoutMs != null) {
            delay(timeoutMs)
            onDismiss()
        }
    }
    val amount = item.guess.amountIdr ?: parseAmountInput(amountText)
    // A guessed target equal to this wallet means money came in from another own wallet: nothing to pick.
    val incomingMove = item.guess.targetWallet == item.walletLabel
    val ready = amount != null && (kind != "transfer" || incomingMove || target != null)

    // No animateContentSize: the card lives in a wrap-content overlay window, so a height that eases frame by
    // frame resizes the window every frame (stutter). Rows swap with their own fade/scale and the height snaps.
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = PusatColors.bgSurface,
        shadowElevation = 10.dp,
        border = BorderStroke(1.dp, PusatColors.lineSoft),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (header != null) {
                    Box(Modifier.weight(1f)) { header() }
                } else {
                    AppIconWell(walletIconFor(item.walletLabel), Modifier.clip(CircleShape),
                        size = 34.dp, background = walletTint(item.walletLabel), tint = Color.White)
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(item.walletLabel, style = MaterialTheme.typography.labelLarge, color = PusatColors.textInk)
                        Text("baru saja", style = MaterialTheme.typography.labelSmall, color = PusatColors.textMuted)
                    }
                }
                ExtraBadge(extra)
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.semantics { contentDescription = "Tutup" },
                ) {
                    Text("✕", style = MaterialTheme.typography.titleMedium, color = PusatColors.textMuted)
                }
            }
            item.guess.amountIdr?.let {
                val income = kind == "income"
                RollingRupiah(it, MaterialTheme.typography.headlineSmall, modifier = amountModifier.testTag("amount_display"),
                    color = if (income) PusatColors.statusOk else PusatColors.textInk,
                    format = { v -> (if (income) "+" else "") + formatRupiah(v) })
            }
            StaggerItem(0, Modifier.fillMaxWidth()) {
                Text(
                    item.guess.snippet,
                    style = MaterialTheme.typography.bodySmall,
                    color = PusatColors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        StaggerItem(1) { KindChips(kind) { kind = it; touched = true } }
        if (item.guess.amountIdr == null) {
            StaggerItem(2, Modifier.fillMaxWidth()) {
                OutlinedTextField(amountText, { amountText = it; touched = true }, label = { Text("Nominal") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    modifier = Modifier.fillMaxWidth().testTag("amount")
                        .onFocusChanged { if (it.isFocused) touched = true })
            }
        }
        StaggerItem(3, Modifier.fillMaxWidth()) {
            OutlinedTextField(note, { note = it; touched = true }, label = { Text("Catatan") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("note").onFocusChanged { if (it.isFocused) touched = true })
        }
        val pickers: @Composable (String) -> Unit = { k ->
            when (k) {
                "spending" -> FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CATEGORIES.forEachIndexed { i, c ->
                        ChipPop(i) {
                            FilterChip(selected = category == c, onClick = { category = c; touched = true }, label = { Text(c) })
                        }
                    }
                }
                "transfer" -> if (incomingMove) {
                    Text("masuk ke ${item.walletLabel} dari dompet sendiri", style = MaterialTheme.typography.bodySmall,
                        color = PusatColors.textMuted)
                } else FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OWN_WALLETS.filter { it != item.walletLabel }.forEachIndexed { i, w ->
                        ChipPop(i) {
                            FilterChip(selected = target == w, onClick = { target = w; touched = true }, label = { Text("ke $w") })
                        }
                    }
                }
            }
        }
        if (reduced) pickers(kind) else AnimatedContent(
            targetState = kind,
            transitionSpec = {
                ((fadeIn(TerasMotion.GentleSpring) + scaleIn(TerasMotion.GentleSpring, initialScale = 0.94f)) togetherWith
                    (fadeOut(RowSwapExit) + scaleOut(RowSwapExit, targetScale = 0.94f))).using(SizeTransform(clip = false) { _, _ -> snap() })
            },
            label = "qc-pickers",
        ) { pickers(it) }
        Row {
            Spacer(Modifier.weight(1f))
            StaggerItem(4) {
                Button(
                    onClick = {
                        onSave(ChoicePick(kind, note.trim().ifBlank { null }, if (kind == "spending") category else null,
                            if (kind == "transfer" && !incomingMove) target else null, amount))
                    },
                    enabled = ready,
                    colors = ButtonDefaults.buttonColors(containerColor = PusatColors.orangeDeep),
                ) { Text("Simpan") }
            }
        }
        }
    }
}
