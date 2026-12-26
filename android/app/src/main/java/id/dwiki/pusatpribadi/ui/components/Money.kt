package id.dwiki.pusatpribadi.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs

private const val MINUS = "−"

/** 25000 → "Rp25.000"; negatives use U+2212. */
fun formatRupiah(v: Long): String {
    val digits = abs(v).toString().reversed().chunked(3).joinToString(".").reversed()
    return (if (v < 0) MINUS else "") + "Rp" + digits
}

private fun trimmed(value: BigDecimal): String =
    value.stripTrailingZeros().toPlainString().replace('.', ',')

/** 1850000 → "Rp1,85jt", 412000 → "Rp412rb", 999 → "Rp999". */
fun formatShort(v: Long): String {
    val a = abs(v)
    val body = when {
        a >= 1_000_000 -> trimmed(BigDecimal(a).divide(BigDecimal(1_000_000), 2, RoundingMode.HALF_UP)) + "jt"
        a >= 1_000 -> trimmed(BigDecimal(a).divide(BigDecimal(1_000), if (a < 10_000) 1 else 0, RoundingMode.HALF_UP)) + "rb"
        else -> a.toString()
    }
    return (if (v < 0) MINUS else "") + "Rp" + body
}

/** Server colour tokens ("orange/main") → palette colours. */
@Composable
@ReadOnlyComposable
fun colorForToken(token: String?): Color = when (token) {
    "orange/main" -> PusatColors.orangeMain
    "orange/peach" -> PusatColors.orangePeach
    "orange/deep" -> PusatColors.orangeDeep
    "orange/tint" -> PusatColors.orangeTint
    "gray/sand" -> PusatColors.graySand
    "gray/stone" -> PusatColors.grayStone
    else -> PusatColors.grayCharcoal
}

/** Arc colours by rank: the biggest category is the strongest orange, the remainder is sand. */
val ARC_COLORS: List<Color>
    @Composable
    @ReadOnlyComposable
    get() = listOf(PusatColors.orangeMain, PusatColors.orangePeach, PusatColors.orangeDeep, PusatColors.graySand)
