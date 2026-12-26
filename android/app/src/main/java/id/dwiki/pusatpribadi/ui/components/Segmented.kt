package id.dwiki.pusatpribadi.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import id.dwiki.pusatpribadi.ui.theme.PusatColors

/** A pill switch (Minggu/Bulan, Pengeluaran/Pemasukan/Transfer); the chosen segment is a raised surface. */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().background(PusatColors.bgSunken, RoundedCornerShape(14.dp)).padding(4.dp)) {
        options.forEach { (value, label) ->
            val on = value == selected
            val bg by animateColorAsState(if (on) PusatColors.bgSurface else Color.Transparent, tween(180), label = "seg")
            Box(
                Modifier.weight(1f).heightIn(min = 40.dp).background(bg, RoundedCornerShape(10.dp))
                    .clickable(role = Role.Tab) { onSelect(value) }.testTag("seg-$label"),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge,
                    color = if (on) PusatColors.textInk else PusatColors.textMuted)
            }
        }
    }
}

/** A selectable chip; disabled chips are dimmed and not clickable. */
@Composable
fun ChoiceChip(text: String, on: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val bg = when {
        on -> PusatColors.orangeMain
        else -> PusatColors.bgSunken
    }
    val fg = when {
        on -> MaterialTheme.colorScheme.onSecondary
        enabled -> PusatColors.textInk
        else -> PusatColors.textMuted.copy(alpha = 0.5f)
    }
    Box(
        modifier.heightIn(min = 36.dp).background(bg, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = fg, style = MaterialTheme.typography.labelLarge) }
}
