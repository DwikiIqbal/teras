package id.dwiki.pusatpribadi.ui.arsip

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import id.dwiki.pusatpribadi.data.remote.ScanFolderDto
import id.dwiki.pusatpribadi.scan.MAX_TITLE
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import kotlinx.coroutines.launch

/**
 * Dynamic save-scan sheet with server folder tree picker and inline "+ Folder baru".
 */
@Composable
fun ScanSaveSheet(
    defaultName: String,
    pages: Int,
    folders: List<ScanFolderDto>,
    initialFolderPath: String = "tugas",
    onCreateFolder: (suspend (name: String, parentPath: String?) -> Result<ScanFolderDto>)? = null,
    onSave: (folderPath: String, title: String) -> Unit,
    onCancel: () -> Unit,
) {
    val reducedMotion = rememberArsipReducedMotion()
    val scope = rememberCoroutineScope()
    val effectiveFolders = remember(folders) {
        if (folders.isNotEmpty()) folders else defaultSystemFolders()
    }
    var folderList by remember(effectiveFolders) { mutableStateOf(effectiveFolders) }
    var selectedPath by remember(initialFolderPath) { mutableStateOf(initialFolderPath.ifBlank { "tugas" }) }
    var name by remember(defaultName) { mutableStateOf(defaultName) }
    var creatingInline by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var createError by remember { mutableStateOf<String?>(null) }
    var submittingFolder by remember { mutableStateOf(false) }

    val treeItems = remember(folderList) { flattenFolderTree(folderList) }
    val canCreateUnderSelected = canCreateSubfolder(selectedPath)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(20.dp)
            .then(
                if (reducedMotion) Modifier
                else Modifier.animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
            ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Simpan scan", style = MaterialTheme.typography.titleLarge, color = PusatColors.textInk)
        Text("$pages halaman · PDF", style = MaterialTheme.typography.bodySmall, color = PusatColors.textMuted)
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(MAX_TITLE) },
            label = { Text("Nama") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("scan-name"),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Folder tujuan", style = MaterialTheme.typography.labelLarge, color = PusatColors.textMuted)
            if (onCreateFolder != null && canCreateUnderSelected) {
                TextButton(
                    onClick = {
                        creatingInline = !creatingInline
                        createError = null
                    },
                ) {
                    Icon(Icons.Outlined.CreateNewFolder, null, tint = PusatColors.orangeDeep, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("+ Folder baru", color = PusatColors.orangeDeep)
                }
            }
        }

        AnimatedVisibility(
            visible = creatingInline && onCreateFolder != null,
            enter = if (reducedMotion) EnterTransition.None else fadeIn() + expandVertically(),
            exit = if (reducedMotion) ExitTransition.None else fadeOut() + shrinkVertically(),
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = PusatColors.bgSunken,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Buat subfolder di dalam ${folderDisplayLabel(selectedPath, folderList)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = PusatColors.textMuted,
                    )
                    OutlinedTextField(
                        value = newFolderName,
                        onValueChange = { newFolderName = it.take(80); createError = null },
                        label = { Text("Nama folder baru") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("inline-new-folder-name"),
                    )
                    createError?.let {
                        Text(it, color = PusatColors.statusAlert, style = MaterialTheme.typography.bodySmall)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            onClick = {
                                creatingInline = false
                                newFolderName = ""
                                createError = null
                            },
                            enabled = !submittingFolder,
                        ) {
                            Text("Batal", color = PusatColors.textMuted)
                        }
                        Spacer(Modifier.width(6.dp))
                        Button(
                            enabled = !submittingFolder && newFolderName.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = PusatColors.orangeDeep),
                            onClick = {
                                val creator = onCreateFolder ?: return@Button
                                scope.launch {
                                    submittingFolder = true
                                    val res = creator(newFolderName.trim(), selectedPath)
                                    submittingFolder = false
                                    res.onSuccess { created ->
                                        folderList = folderList.filterNot { it.id == created.id } + created
                                        selectedPath = created.path
                                        newFolderName = ""
                                        creatingInline = false
                                        createError = null
                                    }.onFailure { err ->
                                        createError = err.message ?: "Gagal membuat folder"
                                    }
                                }
                            },
                        ) {
                            Text("Buat")
                        }
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .heightIn(max = 200.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(treeItems, key = { it.folder.path }) { item ->
                val isSelected = item.folder.path == selectedPath
                FolderTreeOptionRow(
                    item = item,
                    selected = isSelected,
                    enabled = true,
                    onClick = { selectedPath = item.folder.path },
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onCancel) { Text("Batal", color = PusatColors.textMuted) }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = { onSave(selectedPath, name.trim().ifBlank { defaultName }) },
                colors = ButtonDefaults.buttonColors(containerColor = PusatColors.orangeDeep),
                modifier = Modifier.testTag("scan-save-submit"),
            ) {
                Text("Simpan")
            }
        }
    }
}

/**
 * Dialog for picking a destination folder when moving a document, with inline "+ Folder baru".
 */
@Composable
fun FolderPickerDialog(
    title: String = "Pindah ke folder",
    folders: List<ScanFolderDto>,
    currentFolderPath: String?,
    onSelect: (String) -> Unit,
    onCreateFolder: (suspend (name: String, parentPath: String?) -> Result<ScanFolderDto>)? = null,
    onDismiss: () -> Unit,
) {
    val reducedMotion = rememberArsipReducedMotion()
    val scope = rememberCoroutineScope()
    val effectiveFolders = remember(folders) {
        if (folders.isNotEmpty()) folders else defaultSystemFolders()
    }
    var folderList by remember(effectiveFolders) { mutableStateOf(effectiveFolders) }
    var creatingInline by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var createError by remember { mutableStateOf<String?>(null) }
    var submitting by remember { mutableStateOf(false) }
    val parentForNew = currentFolderPath?.takeIf { canCreateSubfolder(it) }
    val treeItems = remember(folderList) { flattenFolderTree(folderList) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PusatColors.bgSurface,
        title = { Text(title, color = PusatColors.textInk) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (reducedMotion) Modifier
                        else Modifier.animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
                    ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (onCreateFolder != null) {
                    OutlinedButton(
                        onClick = { creatingInline = !creatingInline; createError = null },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.CreateNewFolder, null, tint = PusatColors.orangeDeep, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("+ Folder baru", color = PusatColors.orangeDeep)
                    }
                }
                AnimatedVisibility(
                    visible = creatingInline && onCreateFolder != null,
                    enter = if (reducedMotion) EnterTransition.None else fadeIn() + expandVertically(),
                    exit = if (reducedMotion) ExitTransition.None else fadeOut() + shrinkVertically(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(PusatColors.bgSunken)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val parentLabel = parentForNew?.let { folderDisplayLabel(it, folderList) } ?: "Arsip (root)"
                        Text("Di dalam: $parentLabel", style = MaterialTheme.typography.labelSmall, color = PusatColors.textMuted)
                        OutlinedTextField(
                            value = newFolderName,
                            onValueChange = { newFolderName = it.take(80); createError = null },
                            label = { Text("Nama folder") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        createError?.let {
                            Text(it, color = PusatColors.statusAlert, style = MaterialTheme.typography.bodySmall)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(
                                enabled = !submitting && newFolderName.isNotBlank(),
                                onClick = {
                                    val creator = onCreateFolder ?: return@TextButton
                                    scope.launch {
                                        submitting = true
                                        val res = creator(newFolderName.trim(), parentForNew)
                                        submitting = false
                                        res.onSuccess { created ->
                                            folderList = folderList.filterNot { it.id == created.id } + created
                                            newFolderName = ""
                                            creatingInline = false
                                            onSelect(created.path)
                                        }.onFailure { err ->
                                            createError = err.message ?: "Gagal membuat folder"
                                        }
                                    }
                                },
                            ) {
                                Text("Buat & pindah", color = PusatColors.orangeDeep)
                            }
                        }
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(treeItems, key = { it.folder.path }) { item ->
                        val isCurrent = item.folder.path == currentFolderPath
                        FolderTreeOptionRow(
                            item = item,
                            selected = isCurrent,
                            enabled = !isCurrent,
                            onClick = { onSelect(item.folder.path) },
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal", color = PusatColors.textMuted) }
        },
    )
}

@Composable
private fun FolderTreeOptionRow(
    item: FolderTreeItem,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val indent = (item.depth * 16).dp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) PusatColors.orangeTint else PusatColors.bgSurface)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(start = 10.dp + indent, end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = folderIconForPath(item.folder.path, item.folder.isSystem),
            contentDescription = null,
            tint = if (selected) PusatColors.orangeDeep else PusatColors.textMuted,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = item.folder.name,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (enabled || selected) PusatColors.textInk else PusatColors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = "Dipilih",
                tint = PusatColors.orangeDeep,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
fun CreateFolderDialog(
    parentLabel: String?,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PusatColors.bgSurface,
        title = { Text(if (parentLabel != null) "Subfolder baru" else "Folder baru", color = PusatColors.textInk) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (parentLabel != null) {
                    Text(
                        "Di dalam $parentLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = PusatColors.textMuted,
                    )
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(80) },
                    label = { Text("Nama folder") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("create-folder-name"),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isNotBlank()) onConfirm(trimmed)
                },
            ) {
                Text("Buat", color = PusatColors.orangeDeep)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal", color = PusatColors.textMuted) }
        },
    )
}

@Composable
fun RenameFolderDialog(
    folder: ScanFolderDto,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(folder.id) { mutableStateOf(folder.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PusatColors.bgSurface,
        title = { Text("Ubah nama folder", color = PusatColors.textInk) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(80) },
                label = { Text("Nama folder") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("rename-folder-name"),
            )
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && name.trim() != folder.name,
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isNotBlank()) onConfirm(trimmed)
                },
            ) {
                Text("Simpan", color = PusatColors.orangeDeep)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal", color = PusatColors.textMuted) }
        },
    )
}

@Composable
fun DeleteFolderDialog(
    folder: ScanFolderDto,
    folders: List<ScanFolderDto>,
    onConfirm: (moveDocsTo: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val hasContent = folder.docCount > 0 || folder.childCount > 0
    val targetPath = remember(folder, folders) { defaultMoveDocsTarget(folder, folders) }
    val targetLabel = remember(targetPath, folders) { folderDisplayLabel(targetPath, folders) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PusatColors.bgSurface,
        title = { Text("Hapus folder \"${folder.name}\"?", color = PusatColors.textInk) },
        text = {
            Text(
                text = if (hasContent) {
                    "Semua dokumen di dalam folder ini (termasuk subfolder) akan dipindahkan ke $targetLabel. Tidak ada dokumen yang dihapus."
                } else {
                    "Folder kosong \"${folder.name}\" akan dihapus dari server."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = PusatColors.textMuted,
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(if (hasContent) targetPath else null) },
            ) {
                Text(
                    text = if (hasContent) "Pindah isi & hapus" else "Hapus",
                    color = PusatColors.statusAlert,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal", color = PusatColors.textMuted) }
        },
    )
}
