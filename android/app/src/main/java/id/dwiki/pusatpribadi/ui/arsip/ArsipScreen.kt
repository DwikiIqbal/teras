package id.dwiki.pusatpribadi.ui.arsip

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assignment
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.dwiki.pusatpribadi.data.remote.ScanDto
import id.dwiki.pusatpribadi.data.remote.ScanFolderDto
import id.dwiki.pusatpribadi.scan.ScanFolder
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.components.StaggerItem
import id.dwiki.pusatpribadi.ui.components.TerasMotion
import id.dwiki.pusatpribadi.ui.components.sharedCardBounds
import id.dwiki.pusatpribadi.ui.theme.LocalUiStyle
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.UiStyle
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

fun folderIcon(f: ScanFolder): ImageVector = when (f) {
    ScanFolder.Tugas -> Icons.Outlined.Assignment
    ScanFolder.Berkas -> Icons.Outlined.Badge
    ScanFolder.Pribadi -> Icons.Outlined.Lock
    ScanFolder.Lainnya -> Icons.Outlined.Folder
}

fun folderIconForPath(path: String, isSystem: Boolean = false): ImageVector {
    if (isSystem || !path.contains('/')) {
        ScanFolder.fromId(path.lowercase(Locale.ROOT))?.let { return folderIcon(it) }
    }
    return Icons.Outlined.Folder
}

private val DATE = DateTimeFormatter.ofPattern("d MMM yyyy · HH.mm", Locale.forLanguageTag("id-ID"))

fun scanDate(iso: String): String = runCatching {
    OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.of("Asia/Jakarta")).format(DATE)
}.getOrDefault("")

fun sizeText(bytes: Long): String = when {
    bytes >= 1_000_000 -> "%.1f MB".format(Locale.ROOT, bytes / 1_000_000.0)
    else -> "${(bytes / 1000).coerceAtLeast(1)} KB"
}

@Composable
internal fun ScanFab(onScan: () -> Unit) {
    ExtendedFloatingActionButton(
        onClick = onScan,
        containerColor = PusatColors.orangeDeep,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        icon = { Icon(Icons.Outlined.DocumentScanner, null) },
        text = { Text("Scan") },
    )
}

internal fun folderCountSubtitle(docCount: Int, childCount: Int, waitingCount: Int): String {
    val parts = mutableListOf<String>()
    if (docCount > 0) parts += "$docCount dokumen"
    if (childCount > 0) parts += "$childCount subfolder"
    if (waitingCount > 0) parts += "$waitingCount menunggu"
    return if (parts.isEmpty()) "Kosong" else parts.joinToString(" · ")
}

/** Root Arsip folder grid: system folders + custom root folders, with "+ Folder" creation. */
@Composable
fun ArsipScreen(vm: ArsipViewModel, onOpenFolder: (String) -> Unit, onScan: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val reducedMotion = LocalReducedMotion.current
    LaunchedEffect(Unit) { vm.loadSummary() }

    val effectiveFolders = remember(ui.folders, ui.summary) {
        if (ui.folders.isNotEmpty()) ui.folders else defaultSystemFolders(ui.summary?.counts.orEmpty())
    }
    val rootFolders = remember(effectiveFolders) { childFoldersOf(effectiveFolders, parentId = null) }

    var showCreateDialog by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<ScanFolderDto?>(null) }
    var renameTarget by remember { mutableStateOf<ScanFolderDto?>(null) }
    var deleteTarget by remember { mutableStateOf<ScanFolderDto?>(null) }

    Scaffold(containerColor = PusatColors.bgCream, floatingActionButton = { ScanFab(onScan) }) { pad ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(2) }) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "Folder arsip",
                        style = MaterialTheme.typography.titleSmall,
                        color = PusatColors.textMuted,
                    )
                    OutlinedButton(onClick = { showCreateDialog = true }) {
                        Icon(
                            Icons.Outlined.CreateNewFolder,
                            contentDescription = null,
                            tint = PusatColors.orangeDeep,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("+ Folder", color = PusatColors.orangeDeep)
                    }
                }
            }
            if (ui.pending.isNotEmpty()) {
                item(key = "pending-banner", span = { GridItemSpan(2) }) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .then(if (reducedMotion) Modifier else Modifier.animateItem())
                            .clip(RoundedCornerShape(14.dp))
                            .background(PusatColors.orangeTint)
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.CloudUpload, null, tint = PusatColors.orangeDeep)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${ui.pending.size} scan menunggu kirim ke server",
                            color = PusatColors.textInk,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            itemsIndexed(rootFolders, key = { _, it -> it.path }) { idx, f ->
                val waiting = ui.pending.count { it.folder == f.path }
                val icon = folderIconForPath(f.path, f.isSystem)
                Box(if (reducedMotion) Modifier else Modifier.animateItem()) {
                    val card: @Composable () -> Unit = {
                        val source = remember { MutableInteractionSource() }
                        val pressed by source.collectIsPressedAsState()
                        val scale = if (reducedMotion) {
                            1f
                        } else {
                            animateFloatAsState(
                                targetValue = if (pressed) 0.975f else 1f,
                                animationSpec = TerasMotion.SnappySpring,
                                label = "arsipFolderPress",
                            ).value
                        }
                        val cardShape = RoundedCornerShape(22.dp)
                        val isSiluet = LocalUiStyle.current == UiStyle.Siluet
                        Surface(
                            shape = cardShape,
                            color = PusatColors.bgSurface,
                            border = if (isSiluet) BorderStroke(1.dp, PusatColors.lineSoft) else null,
                            shadowElevation = if (isSiluet) 0.dp else 1.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(126.dp)
                                .sharedCardBounds("arsip-folder-${f.path}")
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                },
                        ) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .clip(cardShape)
                                    .clickable(
                                        interactionSource = source,
                                        indication = LocalIndication.current,
                                    ) { onOpenFolder(f.path) },
                            ) {
                                Icon(
                                    icon,
                                    null,
                                    tint = PusatColors.orangeTint,
                                    modifier = Modifier.size(84.dp).align(Alignment.BottomEnd).padding(4.dp),
                                )
                                if (!f.isSystem) {
                                    Box(Modifier.align(Alignment.TopEnd)) {
                                        IconButton(onClick = { menuFor = f }) {
                                            Icon(
                                                Icons.Outlined.MoreVert,
                                                contentDescription = "Opsi folder ${f.name}",
                                                tint = PusatColors.textMuted,
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = menuFor?.id == f.id,
                                            onDismissRequest = { menuFor = null },
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text("Ubah nama") },
                                                onClick = { menuFor = null; renameTarget = f },
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Hapus", color = PusatColors.statusAlert) },
                                                onClick = { menuFor = null; deleteTarget = f },
                                            )
                                        }
                                    }
                                }
                                Column(Modifier.padding(14.dp)) {
                                    Icon(icon, null, tint = PusatColors.orangeDeep)
                                    Spacer(Modifier.weight(1f))
                                    Text(
                                        f.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = PusatColors.textInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        folderCountSubtitle(f.docCount, f.childCount, waiting),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = PusatColors.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    if (idx < 6) StaggerItem(idx) { card() } else card()
                }
            }
            ui.error?.let { e ->
                item(span = { GridItemSpan(2) }) {
                    Text(e, color = PusatColors.statusAlert, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateFolderDialog(
            parentLabel = null,
            onConfirm = { name ->
                showCreateDialog = false
                vm.createFolder(name = name, parentId = null, parentPath = null)
            },
            onDismiss = { showCreateDialog = false },
        )
    }

    renameTarget?.let { target ->
        RenameFolderDialog(
            folder = target,
            onConfirm = { newName ->
                renameTarget = null
                vm.renameFolder(target.id, newName)
            },
            onDismiss = { renameTarget = null },
        )
    }

    deleteTarget?.let { target ->
        DeleteFolderDialog(
            folder = target,
            folders = effectiveFolders,
            onConfirm = { moveTo ->
                deleteTarget = null
                vm.deleteFolder(target, moveDocsTo = moveTo)
            },
            onDismiss = { deleteTarget = null },
        )
    }
}

@Composable
fun ScanThumb(vm: ArsipViewModel, id: Long?, modifier: Modifier = Modifier) {
    val bmp by produceState<Bitmap?>(null, id) { value = id?.let { vm.thumbnail(it) } }
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(PusatColors.bgSunken), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) Image(b.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Icon(Icons.Outlined.PictureAsPdf, null, tint = PusatColors.grayStone)
    }
}

@Composable
internal fun ServerDocRow(vm: ArsipViewModel, d: ScanDto, onClick: () -> Unit, trailing: @Composable () -> Unit) {
    DocRow(
        title = d.title,
        subtitle = "${d.pages} halaman · ${sizeText(d.sizeBytes)} · ${scanDate(d.createdAt)}",
        thumb = { ScanThumb(vm, d.id, Modifier.size(52.dp, 64.dp)) },
        trailing = trailing,
        onClick = onClick,
    )
}

@Composable
internal fun DocRow(
    title: String,
    subtitle: String,
    thumb: @Composable () -> Unit,
    trailing: @Composable () -> Unit,
    onClick: (() -> Unit)?,
) {
    val reducedMotion = LocalReducedMotion.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale = if (reducedMotion || onClick == null) {
        1f
    } else {
        animateFloatAsState(
            targetValue = if (pressed) 0.975f else 1f,
            animationSpec = TerasMotion.SnappySpring,
            label = "docRowPress",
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
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .then(
                    if (onClick != null) {
                        Modifier.clickable(
                            interactionSource = source,
                            indication = LocalIndication.current,
                            onClick = onClick,
                        )
                    } else {
                        Modifier
                    },
                )
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            thumb()
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    color = PusatColors.textInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = PusatColors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            trailing()
        }
    }
}
