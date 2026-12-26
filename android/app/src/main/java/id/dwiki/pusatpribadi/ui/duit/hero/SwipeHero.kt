package id.dwiki.pusatpribadi.ui.duit.hero

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import id.dwiki.pusatpribadi.data.remote.AssetsDto
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.components.RollingRupiah
import id.dwiki.pusatpribadi.ui.components.RotatingChevron
import id.dwiki.pusatpribadi.ui.components.SmoothExpand
import id.dwiki.pusatpribadi.ui.components.TerasMotion
import id.dwiki.pusatpribadi.ui.components.formatRupiah
import id.dwiki.pusatpribadi.ui.components.formatShort
import id.dwiki.pusatpribadi.ui.components.sharedCardBounds
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
private fun assetColors(): List<Color> = listOf(
    PusatColors.orangeMain, PusatColors.orangePeach, PusatColors.graySand,
    PusatColors.grayStone, PusatColors.grayCharcoal,
)

private fun assetChangeText(changeTodayIdr: Long): String =
    (if (changeTodayIdr >= 0) "▲ " else "▼ ") + formatShort(abs(changeTodayIdr))

/** The top card of Ringkasan and Duit: swipe between spending (page 1) and assets (page 2), even while minimized. */
@Composable
fun SwipeHero(
    assets: AssetsDto?,
    onOpenAssets: () -> Unit,
    collapsed: Boolean = false,
    onToggleCollapse: (() -> Unit)? = null,
    spendingCollapsedTitle: String = "Pengeluaran",
    spendingCollapsedSummary: String? = null,
    lightSpendingCard: Boolean = false,
    spending: @Composable () -> Unit,
) {
    val pages = if (assets != null && assets.items.isNotEmpty()) 2 else 1
    val state = rememberPagerState { pages }
    val scope = rememberCoroutineScope()
    val reducedMotion = LocalReducedMotion.current
    val collapsedCorner = if (reducedMotion) {
        if (collapsed) 22.dp else 28.dp
    } else {
        animateDpAsState(
            targetValue = if (collapsed) 22.dp else 28.dp,
            animationSpec = TerasMotion.cardMorphSpring(),
            label = "swipeHeroCorner",
        ).value
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (reducedMotion) Modifier else Modifier.animateContentSize(TerasMotion.gentleSpring())),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HorizontalPager(
            state = state,
            pageSpacing = 12.dp,
            verticalAlignment = Alignment.Top,
            modifier = Modifier.fillMaxWidth(),
        ) { page ->
            // Neighbouring page fades as it slides away, so the swipe feels soft rather than a hard cut.
            val offset = abs(state.currentPage - page + state.currentPageOffsetFraction)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(1f - 0.35f * offset.coerceIn(0f, 1f)),
            ) {
                SmoothExpand(expanded = collapsed && onToggleCollapse != null) {
                    val title = if (page == 1 && assets != null) "Total aset" else spendingCollapsedTitle
                    val summary = if (page == 1 && assets != null) {
                        "${formatRupiah(assets.totalIdr)} · ${assetChangeText(assets.changeTodayIdr)} hari ini"
                    } else {
                        spendingCollapsedSummary ?: "—"
                    }
                    val collapsedSource = remember { MutableInteractionSource() }
                    val collapsedPressed by collapsedSource.collectIsPressedAsState()
                    val collapsedScale = if (reducedMotion) {
                        1f
                    } else {
                        animateFloatAsState(
                            targetValue = if (collapsedPressed) 0.975f else 1f,
                            animationSpec = TerasMotion.SnappySpring,
                            label = "swipeHeroCollapsedPress",
                        ).value
                    }
                    val collapsedShape = RoundedCornerShape(collapsedCorner)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                scaleX = collapsedScale
                                scaleY = collapsedScale
                            },
                        shape = collapsedShape,
                        color = PusatColors.bgHero,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(collapsedShape)
                                .clickable(
                                    interactionSource = collapsedSource,
                                    indication = LocalIndication.current,
                                ) { onToggleCollapse?.invoke() }
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(title, style = MaterialTheme.typography.labelMedium, color = PusatColors.textOnHeroMuted)
                                Text(
                                    summary,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = PusatColors.textOnHero,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(PusatColors.textOnHero.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                RotatingChevron(
                                    expanded = false,
                                    tint = PusatColors.textOnHero,
                                    contentDescription = "Perbesar kartu",
                                )
                            }
                        }
                    }
                }
                SmoothExpand(expanded = !collapsed) {
                    Box(Modifier.fillMaxWidth()) {
                        if (page == 0) spending() else AssetHero(assets!!, onOpenAssets)
                        if (onToggleCollapse != null) {
                            val onLight = page == 0 && lightSpendingCard
                            val pillBg = if (onLight) PusatColors.bgSunken.copy(alpha = 0.92f) else PusatColors.textOnHero.copy(alpha = 0.14f)
                            val pillFg = if (onLight) PusatColors.textInk else PusatColors.textOnHero
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 12.dp, end = 12.dp)
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(pillBg)
                                    .clickable(onClick = onToggleCollapse),
                                contentAlignment = Alignment.Center,
                            ) {
                                RotatingChevron(
                                    expanded = true,
                                    tint = pillFg,
                                    contentDescription = "Perkecil kartu",
                                )
                            }
                        }
                    }
                }
            }
        }
        if (pages > 1) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Pengeluaran", "Aset").forEachIndexed { i, label ->
                    val selected = state.currentPage == i
                    val w = if (reducedMotion) {
                        if (selected) 20.dp else 6.dp
                    } else {
                        animateDpAsState(if (selected) 20.dp else 6.dp, TerasMotion.snappySpring(), label = "dot").value
                    }
                    val a = if (reducedMotion) {
                        if (selected) 1f else 0.4f
                    } else {
                        animateFloatAsState(if (selected) 1f else 0.4f, TerasMotion.SnappySpring, label = "dotAlpha").value
                    }
                    Box(Modifier.width(w).height(6.dp).alpha(a).background(PusatColors.orangeDeep, CircleShape)
                        .semantics { contentDescription = label }
                        .clickable {
                            scope.launch {
                                if (reducedMotion) state.scrollToPage(i)
                                else state.animateScrollToPage(i, animationSpec = TerasMotion.gentleSpring())
                            }
                        })
                }
            }
        }
    }
}

/** Page 2: total assets, today's change and the biggest holdings as one split bar. */
@Composable
fun AssetHero(a: AssetsDto, onOpen: () -> Unit) {
    val shown = a.items.filter { it.balanceIdr > 0 }.sortedByDescending { it.balanceIdr }
    val top = shown.take(4)
    val rest = shown.drop(4).sumOf { it.balanceIdr }
    val parts = top.map { it.name to it.balanceIdr } + (if (rest > 0) listOf("Lainnya" to rest) else emptyList())
    val colors = assetColors()
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale = if (reducedMotion) {
        1f
    } else {
        animateFloatAsState(
            targetValue = if (pressed) 0.975f else 1f,
            animationSpec = TerasMotion.SnappySpring,
            label = "assetHeroPress",
        ).value
    }
    val shape = RoundedCornerShape(28.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .sharedCardBounds("hero-assets")
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        shape = shape,
        color = PusatColors.bgHero,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                    onClick = onOpen,
                )
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Total aset", style = MaterialTheme.typography.labelMedium, color = PusatColors.textOnHeroMuted)
            RollingRupiah(
                value = a.totalIdr,
                style = MaterialTheme.typography.headlineMedium,
                color = PusatColors.textOnHero,
                format = ::formatRupiah,
            )
            val up = a.changeTodayIdr >= 0
            Text(assetChangeText(a.changeTodayIdr) + " hari ini",
                style = MaterialTheme.typography.labelMedium,
                color = if (a.changeTodayIdr == 0L) PusatColors.textOnHeroMuted else if (up) PusatColors.statusOkTint
                else PusatColors.orangePeach)
            val total = parts.sumOf { it.second }.coerceAtLeast(1)
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(PusatColors.grayCharcoal, RoundedCornerShape(99.dp)),
            ) {
                parts.forEachIndexed { i, (_, v) ->
                    Box(Modifier.weight((v.toFloat() / total).coerceAtLeast(0.01f)).fillMaxHeight()
                        .background(colors[i % colors.size]))
                }
            }
            parts.forEachIndexed { i, (name, v) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(colors[i % colors.size], CircleShape))
                    Spacer(Modifier.width(6.dp))
                    Text(name, style = MaterialTheme.typography.bodySmall, color = PusatColors.textOnHero,
                        modifier = Modifier.weight(1f))
                    Text(formatRupiah(v), style = MaterialTheme.typography.bodySmall, color = PusatColors.textOnHeroMuted)
                }
            }
            a.items.count { it.needsOpening }.takeIf { it > 0 }?.let {
                Text("$it dompet belum diisi saldonya", style = MaterialTheme.typography.labelSmall,
                    color = PusatColors.orangePeach, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}
