package id.dwiki.pusatpribadi.ui.keep

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.dwiki.pusatpribadi.data.remote.ChecklistItemDto
import id.dwiki.pusatpribadi.data.remote.KeepNoteDto
import id.dwiki.pusatpribadi.data.remote.KeepNotePatchIn
import id.dwiki.pusatpribadi.ui.common.BodyText
import id.dwiki.pusatpribadi.ui.common.CardTitle
import id.dwiki.pusatpribadi.ui.components.Chip
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.components.OneUiInfoCard
import id.dwiki.pusatpribadi.ui.components.StaggerItem
import id.dwiki.pusatpribadi.ui.theme.LocalPusatDark
import id.dwiki.pusatpribadi.ui.theme.LocalUiStyle
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.UiStyle

private val KEEP_COLORS = listOf(
    "DEFAULT", "YELLOW", "ORANGE", "RED", "GREEN", "TEAL", "BLUE", "PURPLE", "PINK", "GRAY",
)

@Composable
private fun keepColorSurface(colorName: String): Color {
    val dark = LocalPusatDark.current
    return when (colorName.uppercase()) {
        "RED" -> if (dark) Color(0xFF3C2321) else Color(0xFFFCE6E4)
        "ORANGE" -> if (dark) Color(0xFF3E2B1E) else Color(0xFFFDEBD8)
        "YELLOW" -> if (dark) Color(0xFF3A351E) else Color(0xFFFCF4D4)
        "GREEN" -> if (dark) Color(0xFF213526) else Color(0xFFE3F2E5)
        "TEAL" -> if (dark) Color(0xFF1F3536) else Color(0xFFDFF3F3)
        "BLUE", "DARK_BLUE" -> if (dark) Color(0xFF202C3D) else Color(0xFFE2ECF9)
        "PURPLE" -> if (dark) Color(0xFF31243C) else Color(0xFFF0E4F9)
        "PINK" -> if (dark) Color(0xFF3B2430) else Color(0xFFFCE4EE)
        "BROWN" -> if (dark) Color(0xFF362B24) else Color(0xFFF2E8E1)
        "GRAY" -> if (dark) Color(0xFF2C2A29) else Color(0xFFEEECE9)
        else -> PusatColors.bgSurface
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KeepScreen(
    vm: KeepViewModel,
    onEditorOpenChanged: (Boolean) -> Unit = {},
    onAskAgent: ((String) -> Unit)? = null,
) {
    LifecycleResumeEffect(vm) {
        vm.refresh(includeStatus = false)
        onPauseOrDispose { }
    }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val reducedMotion = LocalReducedMotion.current
    val isSiluet = LocalUiStyle.current == UiStyle.Siluet

    var editingNote by remember { mutableStateOf<KeepNoteDto?>(null) }
    var creatingMode by remember { mutableStateOf<Boolean?>(null) } // null = closed, false = text, true = checklist
    var gridMode by rememberSaveable { mutableStateOf(true) }
    val useGrid = isSiluet && gridMode
    val editorActive = creatingMode != null || editingNote != null

    DisposableEffect(editorActive) {
        onEditorOpenChanged(editorActive)
        onDispose {
            if (editorActive) onEditorOpenChanged(false)
        }
    }

    if (creatingMode != null) {
        KeepFullScreenEditor(
            initial = null,
            startAsChecklist = creatingMode == true,
            onDismiss = { creatingMode = null },
            onSaveNew = { title, body, items, color, pinned, labels ->
                vm.createNote(title = title, body = body, listItems = items, color = color, pinned = pinned, labels = labels)
                creatingMode = null
            },
            onUpdate = { _, _ -> },
            onArchive = {},
            onDelete = {},
            onAskAgent = onAskAgent,
        )
        return
    }

    editingNote?.let { note ->
        KeepFullScreenEditor(
            initial = note,
            startAsChecklist = note.listItems != null,
            onDismiss = { editingNote = null },
            onSaveNew = { _, _, _, _, _, _ -> },
            onUpdate = { id, patch ->
                vm.updateNote(id, patch)
                editingNote = null
            },
            onArchive = {
                vm.toggleArchive(note)
                editingNote = null
            },
            onDelete = {
                vm.deleteNote(note.id)
                editingNote = null
            },
            onAskAgent = onAskAgent,
        )
        return
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Google Keep-style pill search bar with embedded Grid/List toggle (no sync button)
            item(key = "keep-search") {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = PusatColors.bgSurface,
                    border = BorderStroke(1.dp, PusatColors.lineSoft),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Search, contentDescription = "Cari", tint = PusatColors.textMuted, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Box(Modifier.weight(1f).padding(vertical = 10.dp)) {
                            if (ui.query.isEmpty()) {
                                Text("Telusuri catatan…", style = MaterialTheme.typography.bodyMedium, color = PusatColors.textMuted)
                            }
                            BasicTextField(
                                value = ui.query,
                                onValueChange = vm::setQuery,
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = PusatColors.textInk),
                                cursorBrush = SolidColor(PusatColors.orangeDeep),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (ui.query.isNotEmpty()) {
                            IconButton(onClick = { vm.setQuery("") }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Outlined.Close, contentDescription = "Hapus pencarian", tint = PusatColors.textMuted, modifier = Modifier.size(18.dp))
                            }
                        }
                        if (isSiluet) {
                            IconButton(onClick = { gridMode = !gridMode }, modifier = Modifier.size(38.dp)) {
                                Icon(
                                    imageVector = if (gridMode) Icons.Outlined.ViewAgenda else Icons.Outlined.GridView,
                                    contentDescription = if (gridMode) "Tampilan daftar" else "Tampilan grid",
                                    tint = PusatColors.textInk,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }

            item(key = "keep-filters") {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    item {
                        FilterPill(
                            label = "Catatan",
                            selected = !ui.showArchived,
                            onClick = { vm.setShowArchived(false) },
                        )
                    }
                    item {
                        FilterPill(
                            label = "Arsip",
                            selected = ui.showArchived,
                            onClick = { vm.setShowArchived(true) },
                        )
                    }
                    items(ui.availableLabels) { lbl ->
                        FilterPill(
                            label = "#$lbl",
                            selected = ui.selectedLabel == lbl,
                            onClick = { vm.setLabelFilter(lbl) },
                        )
                    }
                }
            }

            ui.message?.let { msg ->
                item(key = "keep-message") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(PusatColors.bgSunken)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = PusatColors.textInk, modifier = Modifier.weight(1f))
                        IconButton(onClick = vm::clearMessage, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Outlined.Close, contentDescription = "Tutup", tint = PusatColors.textMuted, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            if (ui.loading && ui.notes.isEmpty()) {
                item(key = "keep-loading") {
                    OneUiInfoCard { BodyText("Memuat catatan…") }
                }
            } else if (ui.notes.isEmpty()) {
                item(key = "keep-empty") {
                    OneUiInfoCard {
                        CardTitle(if (ui.showArchived) "Arsip kosong" else "Belum ada catatan")
                        BodyText(
                            if (ui.showArchived) "Catatan yang diarsipkan akan muncul di sini."
                            else "Tekan tombol + di bawah untuk menulis catatan atau daftar centang baru.",
                        )
                    }
                }
            } else {
                val pinned = ui.pinnedNotes
                val others = ui.otherNotes
                if (pinned.isNotEmpty()) {
                    item(key = "header-pinned") {
                        Text("DISEMATKAN", style = MaterialTheme.typography.labelSmall, color = PusatColors.textMuted)
                    }
                    if (useGrid) {
                        val rows = pinned.chunked(2)
                        itemsIndexed(rows, key = { _, pair -> "pin-row-${pair.first().id}" }) { _, pair ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                pair.forEach { note ->
                                    Box(Modifier.weight(1f)) {
                                        KeepNoteCard(
                                            note = note,
                                            compact = true,
                                            onEdit = { editingNote = note },
                                            onTogglePin = { vm.togglePin(note) },
                                            onToggleChecklist = { itemIdx -> vm.toggleChecklistItem(note.id, itemIdx) },
                                        )
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    } else {
                        itemsIndexed(pinned, key = { _, n -> "pin-${n.id}" }) { idx, note ->
                            Box(if (reducedMotion) Modifier else Modifier.animateItem()) {
                                StaggerItem(idx) {
                                    KeepNoteCard(
                                        note = note,
                                        compact = false,
                                        onEdit = { editingNote = note },
                                        onTogglePin = { vm.togglePin(note) },
                                        onToggleChecklist = { itemIdx -> vm.toggleChecklistItem(note.id, itemIdx) },
                                    )
                                }
                            }
                        }
                    }
                }
                if (others.isNotEmpty()) {
                    if (pinned.isNotEmpty()) {
                        item(key = "header-others") {
                            Text("LAINNYA", style = MaterialTheme.typography.labelSmall, color = PusatColors.textMuted)
                        }
                    }
                    if (useGrid) {
                        val rows = others.chunked(2)
                        itemsIndexed(rows, key = { _, pair -> "note-row-${pair.first().id}" }) { _, pair ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                pair.forEach { note ->
                                    Box(Modifier.weight(1f)) {
                                        KeepNoteCard(
                                            note = note,
                                            compact = true,
                                            onEdit = { editingNote = note },
                                            onTogglePin = { vm.togglePin(note) },
                                            onToggleChecklist = { itemIdx -> vm.toggleChecklistItem(note.id, itemIdx) },
                                        )
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    } else {
                        itemsIndexed(others, key = { _, n -> "note-${n.id}" }) { idx, note ->
                            Box(if (reducedMotion) Modifier else Modifier.animateItem()) {
                                StaggerItem(idx) {
                                    KeepNoteCard(
                                        note = note,
                                        compact = false,
                                        onEdit = { editingNote = note },
                                        onTogglePin = { vm.togglePin(note) },
                                        onToggleChecklist = { itemIdx -> vm.toggleChecklistItem(note.id, itemIdx) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Google Keep-style quick checklist pill + rounded-square + FAB
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = PusatColors.bgSurface,
                border = BorderStroke(1.dp, PusatColors.lineSoft),
                shadowElevation = 2.dp,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { creatingMode = true },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.CheckBox, contentDescription = "Buat daftar centang", tint = PusatColors.orangeDeep)
                }
            }
            FloatingActionButton(
                onClick = { creatingMode = false },
                shape = RoundedCornerShape(18.dp),
                containerColor = PusatColors.orangeMain,
                contentColor = MaterialTheme.colorScheme.onSecondary,
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "Buat catatan")
            }
        }
    }
}

@Composable
private fun FilterPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) PusatColors.orangeTint else PusatColors.bgSurface
    val fg = if (selected) PusatColors.orangeDeep else PusatColors.textMuted
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .border(1.dp, if (selected) PusatColors.orangeMain else PusatColors.lineSoft, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = fg, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeepNoteCard(
    note: KeepNoteDto,
    compact: Boolean,
    onEdit: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleChecklist: (Int) -> Unit,
) {
    val surfaceColor = keepColorSurface(note.color)
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = surfaceColor,
        border = BorderStroke(1.dp, PusatColors.lineSoft),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onEdit),
    ) {
        Column(
            modifier = Modifier.padding(if (compact) 14.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (note.title.isNotBlank() || !compact) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        text = note.title.ifBlank { if (note.listItems != null) "Daftar" else "" },
                        style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = PusatColors.textInk,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (!compact) {
                        IconButton(onClick = onTogglePin, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = Icons.Outlined.PushPin,
                                contentDescription = if (note.pinned) "Lepas sematan" else "Sematkan",
                                tint = if (note.pinned) PusatColors.orangeDeep else PusatColors.textMuted,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                }
            }

            val items = note.listItems
            if (items != null) {
                val shown = if (compact) items.take(5) else items
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    shown.forEachIndexed { idx, item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggleChecklist(idx) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = item.checked,
                                onCheckedChange = { onToggleChecklist(idx) },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = PusatColors.orangeMain,
                                    uncheckedColor = PusatColors.textMuted,
                                ),
                                modifier = Modifier.size(26.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = item.text,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (item.checked) PusatColors.textMuted else PusatColors.textInk,
                                textDecoration = if (item.checked) TextDecoration.LineThrough else TextDecoration.None,
                                maxLines = if (compact) 1 else 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (compact && items.size > shown.size) {
                        Text(
                            "+ ${items.size - shown.size} item lagi",
                            style = MaterialTheme.typography.labelSmall,
                            color = PusatColors.textMuted,
                            modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                        )
                    }
                }
            } else if (note.body.isNotBlank()) {
                Text(
                    text = note.body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = PusatColors.textInk,
                    maxLines = if (compact) 6 else 8,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (note.labels.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    note.labels.take(if (compact) 2 else 6).forEach { lbl ->
                        Chip(text = lbl, bg = PusatColors.bgSunken.copy(alpha = 0.85f), fg = PusatColors.textMuted)
                    }
                }
            }
        }
    }
}

/**
 * Full-screen Google Keep mobile-style note editor:
 * - Full-bleed note color canvas
 * - Clean top bar (Back auto-saves, Pin, Archive, Delete, Simpan)
 * - Borderless Judul + Catatan / Checklist with inline "+ Item daftar"
 * - Fixed bottom toolbar with Checklist toggle, Color Palette strip, and Label editor
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeepFullScreenEditor(
    initial: KeepNoteDto?,
    startAsChecklist: Boolean,
    onDismiss: () -> Unit,
    onSaveNew: (String, String, List<ChecklistItemDto>?, String, Boolean, List<String>) -> Unit,
    onUpdate: (Long, KeepNotePatchIn) -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
    onAskAgent: ((String) -> Unit)? = null,
) {
    var title by remember(initial) { mutableStateOf(initial?.title.orEmpty()) }
    var isChecklist by remember(initial, startAsChecklist) { mutableStateOf(startAsChecklist) }
    var body by remember(initial) { mutableStateOf(initial?.body.orEmpty()) }
    val checklist = remember(initial) {
        mutableStateListOf<ChecklistItemDto>().apply {
            initial?.listItems?.let { addAll(it) }
            if (isEmpty()) add(ChecklistItemDto(text = "", checked = false))
        }
    }
    var color by remember(initial) { mutableStateOf(initial?.color ?: "DEFAULT") }
    var pinned by remember(initial) { mutableStateOf(initial?.pinned ?: false) }
    val labels = remember(initial) {
        mutableStateListOf<String>().apply {
            initial?.labels?.let { addAll(it) }
        }
    }
    var showColorStrip by remember { mutableStateOf(false) }
    var showLabelStrip by remember { mutableStateOf(false) }
    var showAgentStrip by remember { mutableStateOf(false) }
    var newLabelDraft by remember { mutableStateOf("") }

    val targetBg = if (color.equals("DEFAULT", ignoreCase = true)) PusatColors.bgCream else keepColorSurface(color)
    val animatedBg by animateColorAsState(targetBg, tween(220), label = "keep-editor-bg")

    val hasContent = title.isNotBlank() ||
        (!isChecklist && body.isNotBlank()) ||
        (isChecklist && checklist.any { it.text.isNotBlank() })

    fun saveAndClose() {
        if (!hasContent) {
            onDismiss()
            return
        }
        val cleanedItems = if (isChecklist) checklist.filter { it.text.isNotBlank() } else null
        val cleanedLabels = labels.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (initial == null) {
            onSaveNew(title.trim(), if (isChecklist) "" else body, cleanedItems, color, pinned, cleanedLabels)
        } else {
            onUpdate(
                initial.id,
                KeepNotePatchIn(
                    title = title.trim(),
                    body = if (isChecklist) "" else body,
                    listItems = cleanedItems,
                    clearListItems = !isChecklist && initial.listItems != null,
                    color = color,
                    pinned = pinned,
                    labels = cleanedLabels,
                ),
            )
        }
    }

    fun toggleChecklistMode() {
        if (!isChecklist) {
            val lines = body.lines().map { it.trim() }.filter { it.isNotEmpty() }
            checklist.clear()
            if (lines.isEmpty()) checklist.add(ChecklistItemDto("", false))
            else lines.forEach { checklist.add(ChecklistItemDto(it, false)) }
            isChecklist = true
        } else {
            body = checklist.map { it.text.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
            isChecklist = false
        }
    }

    fun commitLabelDraft() {
        val clean = newLabelDraft.trim().removePrefix("#")
        if (clean.isNotEmpty() && labels.none { it.equals(clean, ignoreCase = true) }) {
            labels.add(clean)
        }
        newLabelDraft = ""
    }

    BackHandler { saveAndClose() }
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = animatedBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            // Google Keep Top App Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(animatedBg)
                    .statusBarsPadding()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = ::saveAndClose) {
                    Icon(
                        Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Simpan & kembali",
                        tint = PusatColors.textInk,
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { pinned = !pinned }) {
                    Icon(
                        imageVector = Icons.Outlined.PushPin,
                        contentDescription = if (pinned) "Lepas sematan" else "Sematkan",
                        tint = if (pinned) PusatColors.orangeDeep else PusatColors.textMuted,
                    )
                }
                if (initial != null) {
                    IconButton(onClick = onArchive) {
                        Icon(
                            imageVector = if (initial.archived) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                            contentDescription = if (initial.archived) "Batalkan arsip" else "Arsipkan",
                            tint = PusatColors.textMuted,
                        )
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            Icons.Outlined.Delete,
                            contentDescription = "Hapus catatan",
                            tint = PusatColors.statusAlert,
                        )
                    }
                }
                if (hasContent) {
                    TextButton(onClick = ::saveAndClose) {
                        Text(
                            "Simpan",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = PusatColors.orangeDeep,
                        )
                    }
                }
            }
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(animatedBg)
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                // Expandable Google Keep Color Palette Strip
                AnimatedVisibility(visible = showColorStrip) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(animatedBg)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("Warna catatan", style = MaterialTheme.typography.labelMedium, color = PusatColors.textMuted)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(KEEP_COLORS) { c ->
                                val swatch = keepColorSurface(c)
                                val selected = color.equals(c, ignoreCase = true)
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(swatch)
                                        .border(
                                            width = if (selected) 2.5.dp else 1.dp,
                                            color = if (selected) PusatColors.orangeDeep else PusatColors.lineSoft,
                                            shape = CircleShape,
                                        )
                                        .clickable { color = c },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (selected) {
                                        Icon(Icons.Outlined.Check, contentDescription = "Dipilih", tint = PusatColors.orangeDeep, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                // Expandable Label Quick-Add Strip
                AnimatedVisibility(visible = showLabelStrip) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(animatedBg)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = newLabelDraft,
                            onValueChange = { newLabelDraft = it },
                            placeholder = { Text("Tambah label (mis. kuliah)") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { commitLabelDraft() }),
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = ::commitLabelDraft, enabled = newLabelDraft.isNotBlank()) {
                            Text("Tambah", color = PusatColors.orangeDeep)
                        }
                    }
                }

                // Expandable Contextual Agent Actions Strip
                AnimatedVisibility(visible = showAgentStrip && onAskAgent != null && hasContent) {
                    val noteContent = if (isChecklist) {
                        checklist.filter { it.text.isNotBlank() }
                            .joinToString("\n") { (if (it.checked) "[x] " else "[ ] ") + it.text }
                    } else {
                        body
                    }
                    val noteHeader = title.ifBlank { "Catatan tanpa judul" }
                    val actions = listOf(
                        "Ringkas" to "Ringkas catatan \"$noteHeader\" berikut menjadi poin-poin inti:\n\n$noteContent",
                        "Rapikan teks" to "Rapikan struktur dan bahasa catatan \"$noteHeader\" berikut tanpa mengubah maknanya:\n\n$noteContent",
                        "Jadi daftar tugas" to "Ubah catatan \"$noteHeader\" berikut menjadi daftar tugas (action items) yang jelas dan terurut:\n\n$noteContent",
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(animatedBg)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("Olah catatan di Agent", style = MaterialTheme.typography.labelMedium, color = PusatColors.textMuted)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(actions) { (label, prompt) ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = PusatColors.orangeTint,
                                    border = BorderStroke(1.dp, PusatColors.orangePeach),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable {
                                            saveAndClose()
                                            onAskAgent?.invoke(prompt)
                                        },
                                ) {
                                    Text(
                                        label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = PusatColors.orangeDeep,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = PusatColors.lineSoft)

                // Fixed Google Keep Bottom Toolbar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(animatedBg)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = ::toggleChecklistMode) {
                        Icon(
                            imageVector = if (isChecklist) Icons.AutoMirrored.Outlined.Notes else Icons.Outlined.CheckBox,
                            contentDescription = if (isChecklist) "Ubah ke teks" else "Ubah ke daftar centang",
                            tint = if (isChecklist) PusatColors.orangeDeep else PusatColors.textInk,
                        )
                    }
                    IconButton(onClick = {
                        showColorStrip = !showColorStrip
                        if (showColorStrip) { showLabelStrip = false; showAgentStrip = false }
                    }) {
                        Icon(
                            Icons.Outlined.Palette,
                            contentDescription = "Pilih warna",
                            tint = if (showColorStrip) PusatColors.orangeDeep else PusatColors.textInk,
                        )
                    }
                    IconButton(onClick = {
                        showLabelStrip = !showLabelStrip
                        if (showLabelStrip) { showColorStrip = false; showAgentStrip = false }
                    }) {
                        Icon(
                            Icons.AutoMirrored.Outlined.Label,
                            contentDescription = "Atur label",
                            tint = if (showLabelStrip) PusatColors.orangeDeep else PusatColors.textInk,
                        )
                    }
                    if (onAskAgent != null && hasContent) {
                        IconButton(onClick = {
                            showAgentStrip = !showAgentStrip
                            if (showAgentStrip) { showColorStrip = false; showLabelStrip = false }
                        }) {
                            Icon(
                                Icons.Outlined.AutoAwesome,
                                contentDescription = "Olah di Agent",
                                tint = if (showAgentStrip) PusatColors.orangeDeep else PusatColors.orangeMain,
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = if (isChecklist) "Daftar centang" else "Catatan teks",
                        style = MaterialTheme.typography.labelSmall,
                        color = PusatColors.textMuted,
                        modifier = Modifier.padding(end = 10.dp),
                    )
                }
            }
        },
    ) { innerPadding ->
        // Borderless Google Keep Editor Canvas
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Borderless Title
            Box(Modifier.fillMaxWidth()) {
                if (title.isEmpty()) {
                    Text(
                        text = "Judul",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = PusatColors.textMuted.copy(alpha = 0.65f),
                    )
                }
                BasicTextField(
                    value = title,
                    onValueChange = { title = it },
                    textStyle = MaterialTheme.typography.headlineSmall.copy(
                        color = PusatColors.textInk,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    cursorBrush = SolidColor(PusatColors.orangeDeep),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Body or Interactive Checklist
            if (!isChecklist) {
                Box(Modifier.fillMaxWidth().defaultMinSize(minHeight = 260.dp)) {
                    if (body.isEmpty()) {
                        Text(
                            text = "Catatan",
                            style = MaterialTheme.typography.bodyLarge,
                            color = PusatColors.textMuted.copy(alpha = 0.65f),
                        )
                    }
                    BasicTextField(
                        value = body,
                        onValueChange = { body = it },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = PusatColors.textInk,
                            lineHeight = 24.sp,
                        ),
                        cursorBrush = SolidColor(PusatColors.orangeDeep),
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 260.dp),
                    )
                }
            } else {
                val unchecked = checklist.withIndex().filter { !it.value.checked }
                val checked = checklist.withIndex().filter { it.value.checked }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    unchecked.forEach { (idx, item) ->
                        KeepChecklistEditRow(
                            item = item,
                            onToggle = { checklist[idx] = item.copy(checked = !item.checked) },
                            onTextChange = { checklist[idx] = item.copy(text = it) },
                            onRemove = {
                                if (checklist.size > 1) checklist.removeAt(idx)
                                else checklist[0] = ChecklistItemDto("", false)
                            },
                            onNext = { checklist.add(ChecklistItemDto("", false)) },
                        )
                    }
                    // Inline "+ Item daftar" row just like Google Keep
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { checklist.add(ChecklistItemDto("", false)) }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, tint = PusatColors.textMuted, modifier = Modifier.size(20.dp))
                        Text("Item daftar", style = MaterialTheme.typography.bodyLarge, color = PusatColors.textMuted)
                    }

                    if (checked.isNotEmpty()) {
                        HorizontalDivider(color = PusatColors.lineSoft, modifier = Modifier.padding(vertical = 8.dp))
                        Text(
                            "${checked.size} item dicentang",
                            style = MaterialTheme.typography.labelMedium,
                            color = PusatColors.textMuted,
                        )
                        checked.forEach { (idx, item) ->
                            KeepChecklistEditRow(
                                item = item,
                                onToggle = { checklist[idx] = item.copy(checked = !item.checked) },
                                onTextChange = { checklist[idx] = item.copy(text = it) },
                                onRemove = {
                                    if (checklist.size > 1) checklist.removeAt(idx)
                                    else checklist[0] = ChecklistItemDto("", false)
                                },
                                onNext = {},
                            )
                        }
                    }
                }
            }

            // Labels chips inside note canvas
            if (labels.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    labels.forEach { lbl ->
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(PusatColors.bgSunken.copy(alpha = 0.85f))
                                .clickable { labels.remove(lbl) }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(lbl, style = MaterialTheme.typography.labelMedium, color = PusatColors.textInk)
                            Icon(Icons.Outlined.Close, contentDescription = "Hapus label", tint = PusatColors.textMuted, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KeepChecklistEditRow(
    item: ChecklistItemDto,
    onToggle: () -> Unit,
    onTextChange: (String) -> Unit,
    onRemove: () -> Unit,
    onNext: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = item.checked,
            onCheckedChange = { onToggle() },
            colors = CheckboxDefaults.colors(
                checkedColor = PusatColors.orangeMain,
                uncheckedColor = PusatColors.textMuted,
            ),
        )
        Box(Modifier.weight(1f).padding(vertical = 6.dp)) {
            if (item.text.isEmpty()) {
                Text("Tulis item…", style = MaterialTheme.typography.bodyLarge, color = PusatColors.textMuted.copy(alpha = 0.6f))
            }
            BasicTextField(
                value = item.text,
                onValueChange = onTextChange,
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = if (item.checked) PusatColors.textMuted else PusatColors.textInk,
                    textDecoration = if (item.checked) TextDecoration.LineThrough else TextDecoration.None,
                ),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { onNext() }),
                cursorBrush = SolidColor(PusatColors.orangeDeep),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Outlined.Close, contentDescription = "Hapus item", tint = PusatColors.textMuted, modifier = Modifier.size(18.dp))
        }
    }
}
