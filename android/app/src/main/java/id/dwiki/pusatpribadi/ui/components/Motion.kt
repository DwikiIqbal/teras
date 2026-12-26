package id.dwiki.pusatpribadi.ui.components

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import id.dwiki.pusatpribadi.ui.theme.LocalUiStyle
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.UiStyle
import kotlinx.coroutines.delay

/** True when system animator scale is 0 or the user enabled "Kurangi animasi" in Settings. */
val LocalReducedMotion = staticCompositionLocalOf { false }

/** Nullable shared-transition scope provided by [id.dwiki.pusatpribadi.ui.nav.AppNav]'s root [SharedTransitionLayout]. */
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

/** Nullable animated-visibility scope provided by each navigation destination. */
val LocalAnimatedVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/**
 * Attaches a shared-element bounds transition for [key] when inside both a [SharedTransitionScope]
 * and an [AnimatedVisibilityScope]. Complete no-op when either scope is null or reduced motion is active.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
fun Modifier.sharedCardBounds(key: String): Modifier = composed {
    if (LocalReducedMotion.current) return@composed Modifier
    val sharedScope = LocalSharedTransitionScope.current ?: return@composed Modifier
    val visibilityScope = LocalAnimatedVisibilityScope.current ?: return@composed Modifier
    with(sharedScope) {
        Modifier.sharedBounds(
            sharedContentState = rememberSharedContentState(key = key),
            animatedVisibilityScope = visibilityScope,
            boundsTransform = { _, _ -> TerasMotion.gentleSpring() },
        )
    }
}

/** Returns true when Android system animator duration scale is disabled (0f). */
fun isSystemReducedMotion(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) <= 0f
}.getOrDefault(false)

/** Samsung One UI 9-inspired spring presets and stagger timing tokens for Teras. */
object TerasMotion {
    val SnappySpring: SpringSpec<Float> = spring(dampingRatio = 0.78f, stiffness = 480f)
    val GentleSpring: SpringSpec<Float> = spring(dampingRatio = 0.85f, stiffness = 320f)
    val CardMorphSpring: SpringSpec<Float> = spring(dampingRatio = 0.82f, stiffness = 360f)

    fun <T> snappySpring(): SpringSpec<T> = spring(dampingRatio = 0.78f, stiffness = 480f)
    fun <T> gentleSpring(): SpringSpec<T> = spring(dampingRatio = 0.85f, stiffness = 320f)
    fun <T> cardMorphSpring(): SpringSpec<T> = spring(dampingRatio = 0.82f, stiffness = 360f)

    fun staggerDelayMs(index: Int): Int = index.coerceIn(0, 5) * 32
}

/** Odometer per-character vertical rolling rupiah display; renders instant [Text] under reduced motion. */
@Composable
fun RollingRupiah(
    value: Long,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    format: (Long) -> String,
) {
    val formatted = format(value)
    if (LocalReducedMotion.current) {
        Text(text = formatted, style = style, color = color, modifier = modifier)
        return
    }

    var previousValue by remember { mutableLongStateOf(value) }
    val increasing = value >= previousValue
    SideEffect { previousValue = value }

    Row(
        modifier = modifier.semantics(mergeDescendants = true) {
            text = AnnotatedString(formatted)
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        formatted.forEachIndexed { index, ch ->
            key(formatted.length - 1 - index) {
                AnimatedContent(
                    targetState = ch,
                    transitionSpec = {
                        val enter = slideInVertically(
                            animationSpec = TerasMotion.snappySpring(),
                            initialOffsetY = { if (increasing) it else -it },
                        ) + fadeIn(animationSpec = TerasMotion.SnappySpring)
                        val exit = slideOutVertically(
                            animationSpec = TerasMotion.snappySpring(),
                            targetOffsetY = { if (increasing) -it else it },
                        ) + fadeOut(animationSpec = TerasMotion.SnappySpring)
                        (enter togetherWith exit).using(SizeTransform(clip = true))
                    },
                    label = "rolling-rupiah-char",
                ) { char ->
                    Text(
                        text = char.toString(),
                        style = style,
                        color = color,
                        softWrap = false,
                        maxLines = 1,
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                }
            }
        }
    }
}

/** Delegates to [RollingRupiah] so existing rupiah displays get rolling digits automatically. */
@Composable
fun AnimatedRupiah(
    value: Long,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    format: (Long) -> String,
) {
    RollingRupiah(value = value, style = style, color = color, modifier = modifier, format = format)
}

/** Samsung One UI 9 style dynamic info card with spring press scale, corner/elevation morph, and content resize. */
@Composable
fun OneUiInfoCard(
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
    cornerRadiusExpanded: Dp = 28.dp,
    cornerRadiusCollapsed: Dp = 22.dp,
    containerColor: Color = PusatColors.bgSurface,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(22.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val scale = if (reducedMotion || onClick == null) {
        1f
    } else {
        animateFloatAsState(
            targetValue = if (pressed) 0.975f else 1f,
            animationSpec = TerasMotion.SnappySpring,
            label = "oneui-card-press",
        ).value
    }

    val targetCorner = if (expanded) cornerRadiusExpanded else cornerRadiusCollapsed
    val cornerRadius = if (reducedMotion) {
        targetCorner
    } else {
        animateDpAsState(
            targetValue = targetCorner,
            animationSpec = TerasMotion.cardMorphSpring(),
            label = "oneui-card-corner",
        ).value
    }

    val targetElevation = if (expanded) 4.dp else 1.dp
    val shadowElevation = if (reducedMotion) {
        targetElevation
    } else {
        animateDpAsState(
            targetValue = targetElevation,
            animationSpec = TerasMotion.cardMorphSpring(),
            label = "oneui-card-elevation",
        ).value
    }

    val shape = RoundedCornerShape(cornerRadius)
    val contentSizeModifier = if (reducedMotion) {
        Modifier
    } else {
        Modifier.animateContentSize(animationSpec = TerasMotion.gentleSpring())
    }
    val clickModifier = if (onClick != null) {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            onClick = onClick,
        )
    } else {
        Modifier
    }

    val isSiluet = LocalUiStyle.current == UiStyle.Siluet
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        shape = shape,
        color = containerColor,
        border = if (isSiluet && containerColor == PusatColors.bgSurface) BorderStroke(1.dp, PusatColors.lineSoft) else null,
        shadowElevation = if (isSiluet) 0.dp else shadowElevation,
        tonalElevation = if (isSiluet) 0.dp else if (expanded) 2.dp else 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .then(clickModifier)
                .then(contentSizeModifier)
                .padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

/** Staggered entrance fade + 14.dp vertical slide capped at index 5; instant under reduced motion. */
@Composable
fun StaggerItem(
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (LocalReducedMotion.current) {
        Box(modifier = modifier) { content() }
        return
    }

    val progress = remember { Animatable(0f) }
    val slidePx = with(LocalDensity.current) { 14.dp.toPx() }
    LaunchedEffect(Unit) {
        val delayMs = TerasMotion.staggerDelayMs(index)
        if (delayMs > 0) delay(delayMs.toLong())
        progress.animateTo(1f, TerasMotion.GentleSpring)
    }

    Box(
        modifier = modifier.graphicsLayer {
            alpha = progress.value.coerceIn(0f, 1f)
            translationY = (1f - progress.value) * slidePx
        },
    ) {
        content()
    }
}

/** Smooth vertical expand/collapse paired with fade using [TerasMotion.GentleSpring]; instant under reduced motion. */
@Composable
fun SmoothExpand(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (LocalReducedMotion.current) {
        if (expanded) Box(modifier = modifier) { content() }
        return
    }

    AnimatedVisibility(
        visible = expanded,
        modifier = modifier,
        enter = expandVertically(TerasMotion.gentleSpring(), expandFrom = Alignment.Top) +
            fadeIn(TerasMotion.GentleSpring),
        exit = shrinkVertically(TerasMotion.gentleSpring(), shrinkTowards = Alignment.Top) +
            fadeOut(TerasMotion.GentleSpring),
    ) {
        content()
    }
}

/** Chevron that rotates 180 degrees with [TerasMotion.SnappySpring]; instant under reduced motion. */
@Composable
fun RotatingChevron(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    tint: Color = PusatColors.textMuted,
    contentDescription: String? = null,
) {
    val target = if (expanded) 180f else 0f
    val angle = if (LocalReducedMotion.current) {
        target
    } else {
        animateFloatAsState(
            targetValue = target,
            animationSpec = TerasMotion.SnappySpring,
            label = "chevron",
        ).value
    }
    Icon(
        imageVector = Icons.Outlined.ExpandMore,
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier.graphicsLayer { rotationZ = angle },
    )
}

/** Clickable that springs to 97.5% while pressed; stays 100% under reduced motion. */
fun Modifier.pressScale(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val reducedMotion = LocalReducedMotion.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale = if (reducedMotion) {
        1f
    } else {
        animateFloatAsState(
            targetValue = if (pressed) 0.975f else 1f,
            animationSpec = TerasMotion.SnappySpring,
            label = "press",
        ).value
    }
    graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = source, indication = LocalIndication.current, enabled = enabled, onClick = onClick)
}
