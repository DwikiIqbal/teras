package id.dwiki.pusatpribadi.ui.goals

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.dwiki.pusatpribadi.data.DuitRepository
import id.dwiki.pusatpribadi.data.Loadable
import id.dwiki.pusatpribadi.data.remote.GoalDto
import id.dwiki.pusatpribadi.ui.common.BodyText
import id.dwiki.pusatpribadi.ui.common.CardTitle
import id.dwiki.pusatpribadi.ui.common.PrimaryButton
import id.dwiki.pusatpribadi.ui.common.PusatCard
import id.dwiki.pusatpribadi.ui.common.PusatTextField
import id.dwiki.pusatpribadi.ui.common.SecondaryButton
import id.dwiki.pusatpribadi.ui.components.Chip
import id.dwiki.pusatpribadi.ui.components.TargetRingsSilhouette
import id.dwiki.pusatpribadi.ui.components.formatShort
import id.dwiki.pusatpribadi.ui.detail.CATEGORY_NAMES
import id.dwiki.pusatpribadi.ui.theme.LocalUiStyle
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.UiStyle

/** Server states: saving → ok/done; limit → ok/warning/over. */
private fun stateLabel(g: GoalDto): String? = when (g.status.state) {
    "done" -> "Tercapai"
    "warning" -> "Hampir habis"
    "over" -> "Lewat batas"
    "ok" -> if (g.type == "limit") "Aman" else null
    else -> null
}

/** Goal list ("Target") with a sheet to add or edit one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoalsScreen(repo: DuitRepository) {
    var reload by remember { mutableIntStateOf(0) }
    val goals by produceState(Loadable<List<GoalDto>>(null, true, null), reload) { repo.goals().collect { value = it } }
    var editing by remember { mutableStateOf<GoalDto?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val isSiluet = LocalUiStyle.current == UiStyle.Siluet
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { PrimaryButton("Tambah target", onClick = { adding = true }) }
        goals.error?.let { e -> item { Text(e, color = PusatColors.statusAlert, style = MaterialTheme.typography.bodySmall) } }
        val list = goals.data.orEmpty().filter { !it.archived }
        if (list.isEmpty() && !goals.loading) {
            item {
                PusatCard {
                    Box(Modifier.fillMaxWidth()) {
                        if (isSiluet) {
                            TargetRingsSilhouette(
                                color = PusatColors.orangeDeep.copy(alpha = 0.16f),
                                modifier = Modifier.align(Alignment.CenterEnd).size(52.dp),
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (isSiluet) CardTitle("Belum ada target")
                            BodyText(if (isSiluet) "Buat target nabung atau batas belanja bulanan lewat tombol di atas." else "Belum ada target.")
                        }
                    }
                }
            }
        }
        items(list, key = { it.id }) { g ->
            PusatCard(Modifier.clickable { editing = g }) {
                Box(Modifier.fillMaxWidth()) {
                    if (isSiluet) {
                        TargetRingsSilhouette(
                            color = (if (g.status.state == "over") PusatColors.statusAlert else PusatColors.orangeMain).copy(alpha = 0.12f),
                            modifier = Modifier.align(Alignment.TopEnd).size(48.dp),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            CardTitle(g.name)
                            Spacer(Modifier.weight(1f))
                            Chip(if (g.type == "limit") "Batas belanja" else "Target nabung", PusatColors.bgSunken, PusatColors.textMuted)
                        }
                        LinearProgressIndicator(
                            progress = { (g.status.pct / 100).toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (isSiluet) Modifier.height(8.dp).clip(RoundedCornerShape(999.dp)) else Modifier),
                            color = if (g.status.state == "over") PusatColors.statusAlert else PusatColors.orangeMain,
                            trackColor = PusatColors.bgSunken,
                        )
                        BodyText(listOfNotNull("${formatShort(g.status.progressIdr)} dari ${formatShort(g.targetIdr)}",
                            stateLabel(g), g.category, g.deadline?.let { "sampai $it" }).joinToString(" · "))
                    }
                }
            }
        }
    }
    val target = editing
    if (adding || target != null) {
        val vm = remember(target?.id, adding) { GoalEditorViewModel(repo, target) }
        ModalBottomSheet(onDismissRequest = { adding = false; editing = null }, containerColor = PusatColors.bgSurface) {
            GoalEditor(vm, target) { adding = false; editing = null; reload++ }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GoalEditor(vm: GoalEditorViewModel, existing: GoalDto?, onDone: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    LaunchedEffect(ui.saved) { if (ui.saved) onDone() }
    LaunchedEffect(vm) { vm.loadCategories() }
    var type by rememberSaveable { mutableStateOf(existing?.type ?: "saving") }
    var name by rememberSaveable { mutableStateOf(existing?.name.orEmpty()) }
    var target by rememberSaveable { mutableStateOf(existing?.targetIdr?.toString().orEmpty()) }
    var category by rememberSaveable { mutableStateOf(existing?.category) }
    var deadline by rememberSaveable { mutableStateOf(existing?.deadline.orEmpty()) }
    Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CardTitle(if (existing == null) "Target baru" else "Ubah target")
        if (existing == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("saving" to "Target nabung", "limit" to "Batas belanja").forEach { (k, label) ->
                    val on = k == type
                    Chip(label, if (on) PusatColors.orangeMain else PusatColors.bgSunken,
                        if (on) MaterialTheme.colorScheme.onSecondary else PusatColors.textInk, Modifier.clickable { type = k })
                }
            }
        }
        PusatTextField(name, { name = it }, "Nama", if (type == "limit") "Jajan" else "Laptop")
        PusatTextField(target, { target = it }, if (type == "limit") "Batas per bulan" else "Target", "8jt")
        if (type == "limit") {
            BodyText("Kategori")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (ui.categories.ifEmpty { CATEGORY_NAMES } + listOfNotNull(existing?.category)).distinct().forEach { c ->
                    val on = c == category
                    Chip(c, if (on) PusatColors.orangeMain else PusatColors.bgSunken,
                        if (on) MaterialTheme.colorScheme.onSecondary else PusatColors.textInk, Modifier.clickable { category = c })
                }
            }
        } else {
            PusatTextField(deadline, { deadline = it }, "Tenggat (opsional)", "2027-06-30")
        }
        ui.message?.let { Text(it, color = PusatColors.statusAlert, style = MaterialTheme.typography.bodySmall) }
        PrimaryButton("Simpan", enabled = !ui.busy, onClick = { vm.save(type, name, target, category, deadline) })
        if (existing != null) SecondaryButton("Arsipkan", onClick = vm::archive, enabled = !ui.busy)
    }
}
