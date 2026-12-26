package id.dwiki.pusatpribadi.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.dwiki.pusatpribadi.capture.QuickNoteTarget
import id.dwiki.pusatpribadi.ui.theme.PusatColors

private val QUICK_NOTE_CHIPS = listOf(
    "Makan",
    "Kopi / Jajan",
    "Transport",
    "Belanja",
    "Patungan",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickNoteSheet(
    target: QuickNoteTarget,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    saving: Boolean = false,
) {
    val currentSaving by rememberUpdatedState(saving)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { !currentSaving || it != SheetValue.Hidden },
    )

    ModalBottomSheet(
        onDismissRequest = { if (!saving) onDismiss() },
        sheetState = sheetState,
        containerColor = PusatColors.bgCream,
        contentColor = PusatColors.textInk,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        QuickNoteSheetContent(
            target = target,
            onSave = onSave,
            onDismiss = onDismiss,
            saving = saving,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickNoteSheetContent(
    target: QuickNoteTarget,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    saving: Boolean = false,
) {
    var note by rememberSaveable(target.pkg, target.key, target.postedAtEpochMs) { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(bottom = 24.dp),
    ) {
        PusatCard {
            Text(
                "CATATAN TRANSAKSI",
                style = MaterialTheme.typography.labelSmall,
                color = PusatColors.orangeDeep,
            )
            CardTitle(target.summary)
            if (target.detail.isNotBlank()) {
                BodyText(target.detail, muted = false)
            }
            BodyText("Pilih cepat atau tulis keterangan singkat agar transaksi lebih mudah dilacak.")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QUICK_NOTE_CHIPS.forEach { chip ->
                    val selected = note.trim().equals(chip, ignoreCase = true)
                    FilterChip(
                        selected = selected,
                        onClick = { note = if (selected) "" else chip },
                        enabled = !saving,
                        label = { Text(chip, style = MaterialTheme.typography.labelMedium) },
                        shape = RoundedCornerShape(16.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = PusatColors.bgSunken,
                            labelColor = PusatColors.textInk,
                            selectedContainerColor = PusatColors.orangeTint,
                            selectedLabelColor = PusatColors.orangeDeep,
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = !saving,
                            selected = selected,
                            borderColor = PusatColors.lineSoft,
                            selectedBorderColor = PusatColors.orangePeach,
                        ),
                    )
                }
            }
            PusatTextField(
                value = note,
                onValueChange = { note = it },
                label = "Catatan singkat",
                placeholder = "Contoh: makan siang di warteg",
                enabled = !saving,
            )
            PrimaryButton(
                text = if (saving) "Menyimpan…" else "Simpan catatan",
                onClick = { onSave(note.trim()) },
                enabled = note.isNotBlank() && !saving,
            )
            SecondaryButton(
                text = "Lewati",
                onClick = onDismiss,
                enabled = !saving,
            )
        }
    }
}
