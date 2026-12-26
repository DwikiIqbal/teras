package id.dwiki.pusatpribadi.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.dwiki.pusatpribadi.R
import id.dwiki.pusatpribadi.ui.theme.Bricolage
import id.dwiki.pusatpribadi.ui.theme.PusatColors

/** A server-group or wallet glyph: a bundled drawable or a letter monogram. */
sealed interface AppIcon {
    data class Res(@DrawableRes val id: Int) : AppIcon
    data class Monogram(val text: String) : AppIcon
}

private fun firstLetter(s: String): AppIcon.Monogram =
    AppIcon.Monogram(s.trim().firstOrNull()?.uppercase() ?: "?")

fun serverIconFor(group: String): AppIcon = when (group.trim()) {
    "Immich" -> AppIcon.Res(R.drawable.srv_immich)
    "Ollama" -> AppIcon.Res(R.drawable.srv_ollama)
    "Docker" -> AppIcon.Res(R.drawable.srv_docker)
    "Tailscale" -> AppIcon.Res(R.drawable.srv_tailscale)
    "Chrome", "Browser Hermes" -> AppIcon.Res(R.drawable.srv_chrome)
    "LibreOffice" -> AppIcon.Res(R.drawable.srv_libreoffice)
    "Desktop" -> AppIcon.Res(R.drawable.srv_xfce)
    "Hermes Agent" -> AppIcon.Res(R.drawable.ic_hermes_face)
    "Teras" -> AppIcon.Res(R.drawable.ic_teras_logo)
    "9router" -> AppIcon.Monogram("9R")
    "Samba" -> AppIcon.Monogram("S")
    else -> firstLetter(group)
}

fun walletIconFor(walletLabel: String): AppIcon = when (walletLabel.trim()) {
    "ShopeePay" -> AppIcon.Res(R.drawable.wallet_shopee)
    "GoPay" -> AppIcon.Res(R.drawable.wallet_gojek)
    "DANA" -> AppIcon.Monogram("D")
    "BRImo" -> AppIcon.Monogram("B")
    "Jago" -> AppIcon.Monogram("J")
    "JakOne" -> AppIcon.Monogram("JK")
    else -> firstLetter(walletLabel)
}

/** Brand-ish well colour for a wallet; falls back to the theme charcoal. */
@Composable
fun walletTint(walletLabel: String): Color = when (walletLabel.trim()) {
    "ShopeePay" -> Color(0xFFEE4D2D)
    "GoPay" -> Color(0xFF00AA13)
    "DANA" -> Color(0xFF118EEA)
    "BRImo" -> Color(0xFF00529C)
    "Jago" -> Color(0xFFF5A623)
    "JakOne" -> Color(0xFFE30613)
    else -> PusatColors.grayCharcoal
}

/** Rounded 9 dp well holding the icon (15/26 of [size]) or a bold monogram. */
@Composable
fun AppIconWell(
    icon: AppIcon,
    modifier: Modifier = Modifier,
    size: Dp = 26.dp,
    background: Color = PusatColors.bgSunken,
    tint: Color = PusatColors.textInk,
) {
    Box(
        modifier = modifier.size(size).clip(RoundedCornerShape(9.dp)).background(background),
        contentAlignment = Alignment.Center,
    ) {
        when (icon) {
            is AppIcon.Res -> Image(
                painter = painterResource(icon.id),
                contentDescription = null,
                modifier = Modifier.size(size * 15f / 26f),
                // Hermes face / Teras logo are full-colour; only tint the mono silhouettes.
                colorFilter = if (icon.id.isMonoGlyph()) ColorFilter.tint(tint) else null,
            )
            is AppIcon.Monogram -> Text(
                text = icon.text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = tint,
            )
        }
    }
}

/** Big faint watermark that fills its bounds in `textInk` at [alpha]. */
@Composable
fun AppSilhouette(icon: AppIcon, modifier: Modifier = Modifier, alpha: Float = 0.07f) {
    val ink = PusatColors.textInk
    when (icon) {
        is AppIcon.Res -> Image(
            painter = painterResource(icon.id),
            contentDescription = null,
            modifier = modifier.fillMaxSize(),
            contentScale = ContentScale.Fit,
            alpha = alpha,
            colorFilter = if (icon.id.isTintableSilhouette()) {
                ColorFilter.tint(ink)
            } else {
                ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
            },
        )
        is AppIcon.Monogram -> BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val side = minOf(maxWidth, maxHeight)
            Text(
                text = icon.text,
                fontFamily = Bricolage,
                fontWeight = FontWeight.Bold,
                fontSize = (side.value * if (icon.text.length > 1) 0.55f else 0.75f).sp,
                color = ink.copy(alpha = alpha),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

private val MONO_GLYPHS = intArrayOf(
    R.drawable.srv_immich, R.drawable.srv_ollama, R.drawable.srv_docker, R.drawable.srv_tailscale,
    R.drawable.srv_chrome, R.drawable.srv_libreoffice, R.drawable.srv_xfce,
    R.drawable.wallet_shopee, R.drawable.wallet_gojek,
)

private fun Int.isMonoGlyph() = this in MONO_GLYPHS

private fun Int.isTintableSilhouette() = isMonoGlyph() || this == R.drawable.ic_teras_logo
