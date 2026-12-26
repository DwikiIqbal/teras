package id.dwiki.pusatpribadi.ui.arsip

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.dwiki.pusatpribadi.data.remote.ScanDto
import id.dwiki.pusatpribadi.data.remote.ScanFolderDto
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.components.StaggerItem
import id.dwiki.pusatpribadi.ui.components.TerasMotion
import id.dwiki.pusatpribadi.ui.components.sharedCardBounds
import id.dwiki.pusatpribadi.ui.theme.LocalUiStyle
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.UiStyle

/**
 * Nested folder screen:
 * - Breadcrumb bar (`Arsip › Tugas › Akuntansi Lanjut A`)
 * - "+ Folder" creation button (up to depth 5)
 * - Direct subfolders on top (with rename & zero-loss delete on custom folders)
 * - Waiting/pending scans + server documents below
 */
@Composable
fun ArsipFolderScreen(
    vm: ArsipViewModel,
    folder: String,
    onOpenDoc: (Long) -> Unit,
    onScan: () -> Unit,
    onOpenFolder: (String) -> Unit = {},
    onNavigateBreadcrumb: (String?) -> Unit = {},
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val reducedMotion = LocalReducedMotion.current
    val isSiluet = LocalUiStyle.current == UiStyle.Siluet
    LaunchedEffect(folder) { vm.loadFolder(folder) }

    val effectiveFolders = remember(ui.folders, ui.summary) {
        if (ui.folders.isNotEmpty()) ui.folders else defaultSystemFolders(ui.summary?.counts.orEmpty())
    }
    val currentFolder = remember(effectiveFolders, folder) {
        effectiveFolders.firstOrNull { it.path.equals(folder, ignoreCase = true) }
    }
    val allSubfolders = remember(effectiveFolders, currentFolder) {
        currentFolder?.let { childFoldersOf(effectiveFolders, parentId = it.id) }.orEmpty()
    }
    val breadcrumbs = remember(folder, effectiveFolders) { buildBreadcrumbs(folder, effectiveFolders) }
    val allWaiting = remember(ui.pending, folder) { ui.pending.filter { it.folder == folder } }
    val allowNewSubfolder = canCreateSubfolder(folder)

    var searchQuery by rememberSaveable(folder) { mutableStateOf("") }
    val q = if (isSiluet) searchQuery.trim() else ""
    val subfolders = remember(allSubfolders, q) {
        if (q.isEmpty()) allSubfolders else allSubfolders.filter { it.name.contains(q, ignoreCase = true) }
    }
    val waiting = remember(allWaiting, q) {
        if (q.isEmpty()) allWaiting else allWaiting.filter { it.title.contains(q, ignoreCase = true) }
    }
    val visibleItems = remember(ui.items, q) {
        if (q.isEmpty()) ui.items else ui.items.filter { it.title.contains(q, ignoreCase = true) }
    }

    var showCreateSubfolder by remember { mutableStateOf(false) }
    var folderMenuFor by remember { mutableStateOf<ScanFolderDto?>(null) }
    var renameFolderTarget by remember { mutableStateOf<ScanFolderDto?>(null) }
    var deleteFolderTarget by remember { mutableStateOf<ScanFolderDto?>(null) }

    var docMenuFor by remember { mutableStateOf<ScanDto?>(null) }
    var renameDoc by remember { mutableStateOf<ScanDto?>(null) }
    var moveDoc by remember { mutableStateOf<ScanDto?>(null) }
    var deleteDoc by remember { mutableStateOf<ScanDto?>(null) }

    Scaffold(containerColor = PusatColors.bgCream, floatingActionButton = { ScanFab(onScan) }) { pad ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "breadcrumbs") {
                BreadcrumbBar(
                    crumbs = breadcrumbs,
                    onClickCrumb = { crumb ->
                        if (crumb.path != folder) onNavigateBreadcrumb(crumb.path)
                    },
                    modifier = Modifier.sharedCardBounds("arsip-folder-$folder"),
                )
            }

            item(key = "folder-actions") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (subfolders.isNotEmpty()) "Subfolder (${subfolders.size})" else "Isi folder",
                        style = MaterialTheme.typography.titleSmall,
                        color = PusatColors.textMuted,
                    )
                    if (allowNewSubfolder) {
                        OutlinedButton(onClick = { showCreateSubfolder = true }) {
                            Icon(
                                Icons.Outlined.CreateNewFolder,
                                contentDescription = null,
                                tint = PusatColors.orangeDeep,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("+ Folder", color = PusatColors.orangeDeep)
                        }
                    } else {
                        Text(
                            "Maks. $MAX_FOLDER_DEPTH level",
                            style = MaterialTheme.typography.labelSmall,
                            color = PusatColors.textMuted,
                        )
                    }
                }
            }

            if (isSiluet && (allSubfolders.isNotEmpty() || allWaiting.isNotEmpty() || ui.items.isNotEmpty())) {
                item(key = "folder-search") {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        placeholder = { Text("Cari di folder ini…", color = PusatColors.textMuted) },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = PusatColors.textMuted) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Hapus pencarian")
                                }
                            }
                        },
                    )
                }
            }

            if (subfolders.isNotEmpty()) {
                itemsIndexed(subfolders, key = { _, it -> "sf-${it.id}" }) { idx, sf ->
                    val sfWaiting = ui.pending.count { it.folder == sf.path }
                    Box(if (reducedMotion) Modifier else Modifier.animateItem()) {
                        val row: @Composable () -> Unit = {
                            SubfolderRow(
                                folder = sf,
                                subtitle = folderCountSubtitle(sf.docCount, sf.childCount, sfWaiting),
                                menuExpanded = folderMenuFor?.id == sf.id,
                                onOpen = { onOpenFolder(sf.path) },
                                onOpenMenu = { folderMenuFor = sf },
                                onDismissMenu = { folderMenuFor = null },
                                onRename = { folderMenuFor = null; renameFolderTarget = sf },
                                onDelete = { folderMenuFor = null; deleteFolderTarget = sf },
                            )
                        }
                        if (idx < 6) StaggerItem(idx) { row() } else row()
                    }
                }
                if (waiting.isNotEmpty() || ui.items.isNotEmpty()) {
                    item(key = "docs-header") {
                        Text(
                            "Dokumen",
                            style = MaterialTheme.typography.titleSmall,
                            color = PusatColors.textMuted,
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .then(if (reducedMotion) Modifier else Modifier.animateItem()),
                        )
                    }
                }
            }

            itemsIndexed(waiting, key = { _, it -> "p-${it.id}" }) { idx, p ->
                val cardIdx = subfolders.size + idx
                Box(if (reducedMotion) Modifier else Modifier.animateItem()) {
                    val row: @Composable () -> Unit = {
                        DocRow(
                            title = p.title,
                            subtitle = "${p.pages} halaman · menunggu kirim",
                            thumb = {
                                Box(
                                    Modifier
                                        .size(52.dp, 64.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(PusatColors.orangeTint),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Outlined.CloudUpload, null, tint = PusatColors.orangeDeep)
                                }
                            },
                            trailing = {
                                IconButton(onClick = { vm.deletePending(p) }) {
                                    Icon(Icons.Outlined.Delete, "Hapus", tint = PusatColors.textMuted)
                                }
                            },
                            onClick = null,
                        )
                    }
                    if (cardIdx < 6) StaggerItem(cardIdx) { row() } else row()
                }
            }

            itemsIndexed(visibleItems, key = { _, it -> it.id }) { idx, d ->
                val cardIdx = subfolders.size + waiting.size + idx
                Box(if (reducedMotion) Modifier else Modifier.animateItem()) {
                    val row: @Composable () -> Unit = {
                        ServerDocRow(
                            vm = vm,
                            d = d,
                            onClick = { onOpenDoc(d.id) },
                            trailing = {
                                Box {
                                    IconButton(onClick = { docMenuFor = d }) {
                                        Icon(
                                            Icons.Outlined.MoreVert,
                                            contentDescription = "Opsi dokumen",
                                            tint = PusatColors.textMuted,
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = docMenuFor?.id == d.id,
                                        onDismissRequest = { docMenuFor = null },
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Ganti nama") },
                                            onClick = { docMenuFor = null; renameDoc = d },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Pindah folder") },
                                            onClick = { docMenuFor = null; moveDoc = d },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Hapus", color = PusatColors.statusAlert) },
                                            onClick = { docMenuFor = null; deleteDoc = d },
                                        )
                                    }
                                }
                            },
                        )
                    }
                    if (cardIdx < 6) StaggerItem(cardIdx) { row() } else row()
                }
            }

            if (!ui.loading && ui.items.isEmpty() && waiting.isEmpty() && subfolders.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = ui.error ?: "Belum ada dokumen di folder ini. Ketuk Scan atau + Folder untuk mulai.",
                        color = PusatColors.textMuted,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .padding(vertical = 24.dp)
                            .then(if (reducedMotion) Modifier else Modifier.animateItem()),
                    )
                }
            } else if (ui.error != null) {
                item(key = "error") {
                    Text(
                        ui.error!!,
                        color = PusatColors.statusAlert,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = if (reducedMotion) Modifier else Modifier.animateItem(),
                    )
                }
            }
        }
    }

    if (showCreateSubfolder) {
        CreateFolderDialog(
            parentLabel = folderDisplayLabel(folder, effectiveFolders),
            onConfirm = { name ->
                showCreateSubfolder = false
                vm.createFolder(
                    name = name,
                    parentId = currentFolder?.id?.takeIf { it > 0L },
                    parentPath = folder,
                )
            },
            onDismiss = { showCreateSubfolder = false },
        )
    }

    renameFolderTarget?.let { target ->
        RenameFolderDialog(
            folder = target,
            onConfirm = { newName ->
                renameFolderTarget = null
                vm.renameFolder(target.id, newName)
            },
            onDismiss = { renameFolderTarget = null },
        )
    }

    deleteFolderTarget?.let { target ->
        DeleteFolderDialog(
            folder = target,
            folders = effectiveFolders,
            onConfirm = { moveTo ->
                deleteFolderTarget = null
                vm.deleteFolder(target, moveDocsTo = moveTo)
            },
            onDismiss = { deleteFolderTarget = null },
        )
    }

    renameDoc?.let { target ->
        var name by remember(target.id) { mutableStateOf(target.title) }
        AlertDialog(
            onDismissRequest = { renameDoc = null },
            containerColor = PusatColors.bgSurface,
            title = { Text("Ganti nama") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    if (name.isNotBlank()) vm.rename(target.id, name.trim())
                    renameDoc = null
                }) { Text("Simpan") }
            },
            dismissButton = { TextButton(onClick = { renameDoc = null }) { Text("Batal") } },
        )
    }

    moveDoc?.let { target ->
        FolderPickerDialog(
            title = "Pindah ke folder",
            folders = effectiveFolders,
            currentFolderPath = target.folder,
            onSelect = { destPath ->
                vm.move(target.id, destPath)
                moveDoc = null
            },
            onCreateFolder = { name, parentPath ->
                vm.createFolderResult(name = name, parentPath = parentPath)
            },
            onDismiss = { moveDoc = null },
        )
    }

    deleteDoc?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteDoc = null },
            containerColor = PusatColors.bgSurface,
            title = { Text("Hapus scan?") },
            text = { Text("\"${target.title}\" dihapus dari server. Tidak bisa dibatalkan.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.delete(target.id)
                    deleteDoc = null
                }) { Text("Hapus", color = PusatColors.statusAlert) }
            },
            dismissButton = { TextButton(onClick = { deleteDoc = null }) { Text("Batal") } },
        )
    }
}

@Composable
private fun BreadcrumbBar(
    crumbs: List<BreadcrumbCrumb>,
    onClickCrumb: (BreadcrumbCrumb) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    LaunchedEffect(crumbs.size) { scroll.scrollTo(scroll.maxValue) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(scroll)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        crumbs.forEachIndexed { idx, crumb ->
            val isLast = idx == crumbs.lastIndex
            if (idx > 0) {
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = PusatColors.textMuted,
                    modifier = Modifier.size(16.dp).padding(horizontal = 2.dp),
                )
            }
            Text(
                text = crumb.label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = if (isLast) PusatColors.textInk else PusatColors.orangeDeep,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = !isLast) { onClickCrumb(crumb) }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun SubfolderRow(
    folder: ScanFolderDto,
    subtitle: String,
    menuExpanded: Boolean,
    onOpen: () -> Unit,
    onOpenMenu: () -> Unit,
    onDismissMenu: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val reducedMotion = LocalReducedMotion.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale = if (reducedMotion) {
        1f
    } else {
        animateFloatAsState(
            targetValue = if (pressed) 0.975f else 1f,
            animationSpec = TerasMotion.SnappySpring,
            label = "subfolderRowPress",
        ).value
    }
    val shape = RoundedCornerShape(18.dp)
    val isSiluet = LocalUiStyle.current == UiStyle.Siluet
    Surface(
        shape = shape,
        color = PusatColors.bgSurface,
        border = if (isSiluet) BorderStroke(1.dp, PusatColors.lineSoft) else null,
        shadowElevation = if (isSiluet) 0.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .sharedCardBounds("arsip-folder-${folder.path}")
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .clickable(
                    interactionSource = source,
                    indication = LocalIndication.current,
                    onClick = onOpen,
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(PusatColors.orangeTint),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Folder, contentDescription = null, tint = PusatColors.orangeDeep)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = folder.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = PusatColors.textInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = PusatColors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!folder.isSystem) {
                Box {
                    IconButton(onClick = onOpenMenu) {
                        Icon(
                            Icons.Outlined.MoreVert,
                            contentDescription = "Opsi folder ${folder.name}",
                            tint = PusatColors.textMuted,
                        )
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = onDismissMenu) {
                        DropdownMenuItem(text = { Text("Ubah nama") }, onClick = onRename)
                        DropdownMenuItem(
                            text = { Text("Hapus", color = PusatColors.statusAlert) },
                            onClick = onDelete,
                        )
                    }
                }
            }
        }
    }
}
