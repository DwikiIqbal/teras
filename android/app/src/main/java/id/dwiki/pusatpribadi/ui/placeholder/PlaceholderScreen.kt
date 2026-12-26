package id.dwiki.pusatpribadi.ui.placeholder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.dwiki.pusatpribadi.ui.theme.PusatColors

@Composable
fun PlaceholderScreen(label: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .background(PusatColors.bgSurface, RoundedCornerShape(28.dp))
                .padding(horizontal = 22.dp, vertical = 20.dp),
        ) {
            Text(
                "$label · segera hadir",
                style = MaterialTheme.typography.titleMedium,
                color = PusatColors.textMuted,
            )
        }
    }
}
