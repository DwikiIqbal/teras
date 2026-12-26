package id.dwiki.pusatpribadi.ui.tugas

import id.dwiki.pusatpribadi.ui.components.Chip
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.components.OneUiInfoCard
import id.dwiki.pusatpribadi.ui.components.RotatingChevron
import id.dwiki.pusatpribadi.ui.components.SmoothExpand
import id.dwiki.pusatpribadi.ui.components.StaggerItem
import id.dwiki.pusatpribadi.ui.components.TerasMotion

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.dwiki.pusatpribadi.data.remote.TaskDto
import id.dwiki.pusatpribadi.data.remote.TaskSourceDto
import id.dwiki.pusatpribadi.ui.common.BodyText
import id.dwiki.pusatpribadi.ui.common.CardTitle
import id.dwiki.pusatpribadi.ui.common.PrimaryButton
import id.dwiki.pusatpribadi.ui.common.SecondaryButton
import id.dwiki.pusatpribadi.ui.theme.LocalUiStyle
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.PusatLightPalette
import id.dwiki.pusatpribadi.ui.theme.UiStyle
import java.time.Instant
import java.time.ZonedDateTime

/** Chip colours per source label (DESIGN.md tints). */
@Composable
fun labelColors(label: String): Pair<Color, Color> = when (label) {
    "IFLab" -> PusatColors.orangeTint to PusatColors.orangeDeep
    "V-Class" -> PusatColors.statusOkTint to PusatColors.statusOk
    "Bootcamp" -> PusatColors.orangePeach to PusatLightPalette.textInk
    "Lab" -> PusatColors.graySand to PusatLightPalette.textInk
    else -> PusatColors.bgSunken to PusatColors.textMuted
}

fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
    }
}

fun sourceStatus(s: TaskSourceDto, now: ZonedDateTime): String {
    val mode = when (s.kind) {
        "moodle" -> "Token"
        "ical" -> "Kalender"
        else -> s.kind
    }
    if (!s.hasSecret) return "${s.name} · belum diatur"
    s.lastError?.let { return "${s.name} ($mode) · $it" }
    val at = s.lastSyncAt?.let { runCatching { Instant.parse(it).atZone(now.zone) }.getOrNull() }
        ?: return "${s.name} ($mode) · belum pernah diperbarui"
    return "${s.name} ($mode) · diperbarui " + "%02d.%02d".format(at.hour, at.minute)
}

@Composable
fun taskStatusBadge(t: TaskDto, late: Boolean): Triple<String, Color, Color>? = when {
    t.submissionStatus == "graded" -> Triple(
        "Dinilai" + (t.gradeText?.let { " · $it" } ?: ""),
        PusatColors.statusOkTint,
        PusatColors.statusOk,
    )
    t.submissionStatus == "submitted" || t.status == "submitted" -> Triple(
        "Dikumpul",
        PusatColors.statusOkTint,
        PusatColors.statusOk,
    )
    t.submissionStatus == "draft" -> Triple("Draf", PusatColors.orangeTint, PusatColors.orangeDeep)
    t.submissionStatus == "in_progress" -> Triple("Dikerjakan", PusatColors.orangeTint, PusatColors.orangeDeep)
    t.submissionStatus == "calendar_only" -> Triple("Kalender", PusatColors.bgSunken, PusatColors.textMuted)
    t.status == "done" -> Triple("Selesai", PusatColors.statusOkTint, PusatColors.statusOk)
    late || t.status == "overdue" -> Triple("Lewat tenggat", PusatColors.orangeTint, PusatColors.statusAlert)
    t.submissionStatus == "new" -> Triple("Belum dikumpul", PusatColors.bgSunken, PusatColors.textMuted)
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TugasScreen(
    vm: TugasViewModel,
    now: () -> ZonedDateTime = { ZonedDateTime.now(JAKARTA) },
    onOpenSources: () -> Unit = {},
    onAskHermes: (String) -> Unit = {},
) {
    LifecycleResumeEffect(vm) {
        vm.refresh()
        onPauseOrDispose { }
    }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val reducedMotion = LocalReducedMotion.current
    val isSiluet = LocalUiStyle.current == UiStyle.Siluet
    val context = LocalContext.current
    var adding by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf<TaskDto?>(null) }
    var showDone by rememberSaveable { mutableStateOf(false) }
    var labelFilter by rememberSaveable { mutableStateOf<String?>(null) }
    val current = now()
    val openAll = ui.open.data
    val doneAll = ui.done.data.orEmpty()
    val availableLabels = remember(openAll) {
        openAll.orEmpty().map { it.label }.distinct().sorted()
    }
    val filteredOpen = remember(openAll, labelFilter, isSiluet) {
        val list = openAll ?: return@remember null
        if (!isSiluet || labelFilter == null) list else list.filter { it.label == labelFilter }
    }
    val urgentCount = remember(openAll, current) {
        openAll.orEmpty().count { t ->
            val d = dueOf(t, current.zone)
            t.status == "overdue" || (d != null && d.isBefore(current.plusDays(2)))
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val remote = ui.sources.data.orEmpty().filter { it.kind != "manual" }
            val hasIcalOnly = remote.any { it.kind == "ical" && it.hasSecret }
            if (isSiluet && (openAll != null || doneAll.isNotEmpty())) {
                item(key = "tugas-summary-strip") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TugasStatTile(
                            label = "Aktif",
                            count = openAll?.size ?: 0,
                            accent = PusatColors.textInk,
                            bg = PusatColors.bgSurface,
                            modifier = Modifier.weight(1f),
                        )
                        TugasStatTile(
                            label = "Mendesak",
                            count = urgentCount,
                            accent = if (urgentCount > 0) PusatColors.orangeDeep else PusatColors.textMuted,
                            bg = if (urgentCount > 0) PusatColors.orangeTint else PusatColors.bgSurface,
                            modifier = Modifier.weight(1f),
                        )
                        TugasStatTile(
                            label = "Selesai",
                            count = doneAll.size,
                            accent = PusatColors.statusOk,
                            bg = PusatColors.statusOkTint,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            if (isSiluet && availableLabels.size > 1) {
                item(key = "tugas-label-filters") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            val active = labelFilter == null
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (active) PusatColors.orangeTint else PusatColors.bgSurface)
                                    .border(1.dp, if (active) PusatColors.orangeMain else PusatColors.lineSoft, RoundedCornerShape(14.dp))
                                    .clickable { labelFilter = null }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text("Semua", style = MaterialTheme.typography.labelMedium, color = if (active) PusatColors.orangeDeep else PusatColors.textMuted)
                            }
                        }
                        items(availableLabels) { lbl ->
                            val active = labelFilter == lbl
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (active) PusatColors.orangeTint else PusatColors.bgSurface)
                                    .border(1.dp, if (active) PusatColors.orangeMain else PusatColors.lineSoft, RoundedCornerShape(14.dp))
                                    .clickable { labelFilter = if (active) null else lbl }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(lbl, style = MaterialTheme.typography.labelMedium, color = if (active) PusatColors.orangeDeep else PusatColors.textMuted)
                            }
                        }
                    }
                }
            }
            item(key = "sources-card") {
                Box(if (reducedMotion) Modifier else Modifier.animateItem()) {
                    StaggerItem(0) {
                        OneUiInfoCard(expanded = remote.isNotEmpty() || hasIcalOnly) {
                            if (remote.isEmpty()) {
                                BodyText("Belum ada sumber. Atur kunci IFLab/V-Class di Pengaturan → Sumber tugas.")
                            }
                            remote.forEach { s ->
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        sourceStatus(s, current),
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (s.lastError != null) PusatColors.statusAlert else PusatColors.textMuted,
                                    )
                                    if (s.hasSecret) TextButton(onClick = { vm.segarkan(s.id) }) { Text("Segarkan") }
                                }
                            }
                            if (hasIcalOnly) {
                                Spacer(Modifier.height(6.dp))
                                Row(
                                    Modifier.fillMaxWidth()
                                        .background(PusatColors.orangeTint, RoundedCornerShape(12.dp))
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "Mode Kalender belum membaca status kumpul & materi. Ganti ke Security Key Moodle di Pengaturan.",
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = PusatColors.orangeDeep,
                                    )
                                    TextButton(onClick = onOpenSources) { Text("Atur Token") }
                                }
                            }
                            (ui.message ?: ui.open.error)?.let { Text(it, color = PusatColors.statusAlert, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            }
            val open = filteredOpen
            if (open != null && open.isEmpty()) {
                item(key = "open-empty") {
                    Box(if (reducedMotion) Modifier else Modifier.animateItem()) {
                        StaggerItem(1) {
                            OneUiInfoCard(expanded = false) {
                                BodyText(
                                    if (labelFilter != null) "Tidak ada tugas terbuka untuk $labelFilter."
                                    else "Tidak ada tugas terbuka. Tambah lewat tombol +.",
                                )
                            }
                        }
                    }
                }
            }
            var staggerBase = 1
            groupTasks(open.orEmpty(), current).forEach { group ->
                val groupStart = staggerBase
                staggerBase += group.items.size
                item(key = "h-${group.title}") {
                    Text(
                        group.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = PusatColors.textInk,
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .then(if (reducedMotion) Modifier else Modifier.animateItem()),
                    )
                }
                itemsIndexed(group.items, key = { _, it -> "t-${it.id}" }) { idx, t ->
                    val cardIdx = groupStart + idx
                    Box(if (reducedMotion) Modifier else Modifier.animateItem()) {
                        if (cardIdx < 6) {
                            StaggerItem(cardIdx) {
                                TaskRow(t, current, late = group.title == "Terlambat") { selected = t }
                            }
                        } else {
                            TaskRow(t, current, late = group.title == "Terlambat") { selected = t }
                        }
                    }
                }
            }
            val done = ui.done.data.orEmpty()
            if (done.isNotEmpty()) {
                item(key = "done-section") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .then(if (reducedMotion) Modifier else Modifier.animateItem()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        TextButton(onClick = { showDone = !showDone }) {
                            Text(if (showDone) "Sembunyikan Selesai (${done.size})" else "Selesai (${done.size})")
                            Spacer(Modifier.width(4.dp))
                            RotatingChevron(expanded = showDone, tint = PusatColors.orangeDeep)
                        }
                        SmoothExpand(expanded = showDone) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                done.forEach { t -> TaskRow(t, current, late = false) { selected = t } }
                            }
                        }
                    }
                }
            }
        }
        FloatingActionButton(
            onClick = { adding = true },
            containerColor = PusatColors.orangeDeep,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
        ) { Icon(Icons.Outlined.Add, contentDescription = "Tambah tugas") }
    }

    if (adding) AddTaskSheet(vm = vm, onDismiss = { adding = false })
    selected?.let { t ->
        val isLate = dueOf(t, current.zone)?.isBefore(current) == true || t.status == "overdue"
        val badge = taskStatusBadge(t, isLate)
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { selected = null }, sheetState = sheetState, containerColor = PusatColors.bgSurface) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CardTitle(t.title)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val (bg, fg) = labelColors(t.label)
                    Chip(t.label, bg, fg)
                    badge?.let { (text, bbg, bfg) -> Chip(text, bbg, bfg) }
                }
                BodyText(listOfNotNull(t.courseName, formatDue(t.dueAt, current, full = true).ifEmpty { null }).joinToString(" · "))
                t.description?.takeIf { it.isNotBlank() }?.let { desc ->
                    Text(
                        desc,
                        style = MaterialTheme.typography.bodySmall,
                        color = PusatColors.textInk,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val isDone = t.status == "done" || t.status == "submitted"
                PrimaryButton(if (isDone) "Tandai belum selesai" else "Tandai selesai", onClick = {
                    vm.setDone(t, !isDone); selected = null
                })
                SecondaryButton("Bantu kerjakan di Agent", onClick = {
                    val prompt = buildString {
                        append("Bantu cek dan kerjakan tugas #${t.id}: ${t.title}")
                        t.courseName?.let { append(" ($it)") }
                        append(". Ambil detail tugas dan materi kuliah terkait jika ada.")
                    }
                    selected = null
                    onAskHermes(prompt)
                })
                t.url?.let { url -> SecondaryButton("Buka di situs", onClick = { openUrl(context, url) }) }
                if (t.type == "manual") SecondaryButton("Hapus", onClick = { vm.delete(t); selected = null })
            }
        }
    }
}

@Composable
private fun TugasStatTile(label: String, count: Int, accent: Color, bg: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .border(1.dp, PusatColors.lineSoft, RoundedCornerShape(18.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(count.toString(), style = MaterialTheme.typography.titleLarge, color = accent)
        Text(label, style = MaterialTheme.typography.labelSmall, color = PusatColors.textMuted)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskRow(t: TaskDto, now: ZonedDateTime, late: Boolean, onClick: () -> Unit) {
    val badge = taskStatusBadge(t, late)
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale = if (reducedMotion) {
        1f
    } else {
        animateFloatAsState(
            targetValue = if (pressed) 0.975f else 1f,
            animationSpec = TerasMotion.SnappySpring,
            label = "taskRowPress",
        ).value
    }
    val shape = RoundedCornerShape(20.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        shape = shape,
        color = PusatColors.bgSurface,
        shadowElevation = 1.dp,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                    onClick = onClick,
                )
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(t.title, style = MaterialTheme.typography.bodyLarge, color = PusatColors.textInk, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val (bg, fg) = labelColors(t.label)
                    Chip(t.label, bg, fg)
                    badge?.let { (text, bbg, bfg) -> Chip(text, bbg, bfg) }
                }
                t.courseName?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = PusatColors.textMuted, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(formatDue(t.dueAt, now), style = MaterialTheme.typography.labelLarge,
                color = if (late) PusatColors.statusAlert else PusatColors.textMuted)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTaskSheet(vm: TugasViewModel, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var preview by remember { mutableStateOf<id.dwiki.pusatpribadi.data.remote.TaskPreviewDto?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var request by remember { mutableStateOf(0) }
    LaunchedEffect(request) {
        if (request > 0) {
            vm.preview(text).onSuccess { preview = it; error = null }.onFailure { error = it.message }
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = PusatColors.bgSurface) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CardTitle("Tugas baru")
            id.dwiki.pusatpribadi.ui.common.PusatTextField(text, { text = it; preview = null; error = null }, "Tugas", "laporan AKL jumat")
            error?.let { Text(it, color = PusatColors.statusAlert, style = MaterialTheme.typography.bodySmall) }
            val p = preview
            if (p == null) {
                PrimaryButton("Lanjut", onClick = { if (text.isNotBlank()) request++ }, enabled = text.isNotBlank())
            } else {
                HorizontalDivider(color = PusatColors.lineSoft)
                BodyText(p.title, muted = false)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val (bg, fg) = labelColors(p.label)
                    Chip(p.label, bg, fg)
                    Spacer(Modifier.width(8.dp))
                    BodyText(p.dueAt?.let { formatDue(it, ZonedDateTime.now(JAKARTA), full = true) } ?: "Tanpa tenggat")
                }
                PrimaryButton("Simpan", onClick = { vm.add(p); onDismiss() })
            }
        }
    }
}
