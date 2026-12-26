package id.dwiki.pusatpribadi.ui.arsip

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import id.dwiki.pusatpribadi.data.remote.ScanFolderDto
import id.dwiki.pusatpribadi.scan.ScanFolder
import java.util.Locale

const val MAX_FOLDER_DEPTH = 5
private val SYSTEM_ORDER = listOf("tugas", "berkas", "pribadi", "lainnya")

data class BreadcrumbCrumb(
    val label: String,
    val path: String?,
)

data class FolderTreeItem(
    val folder: ScanFolderDto,
    val depth: Int,
)

/**
 * Builds navigation breadcrumbs starting at `Arsip` (`path == null`).
 * Example: `"tugas/akuntansi-lanjut-a"` -> `[Arsip, Tugas, Akuntansi Lanjut A]`.
 */
fun buildBreadcrumbs(
    folderPath: String?,
    folders: List<ScanFolderDto> = emptyList(),
): List<BreadcrumbCrumb> {
    val root = BreadcrumbCrumb(label = "Arsip", path = null)
    val clean = folderPath?.trim()?.trim('/').orEmpty()
    if (clean.isEmpty()) return listOf(root)

    val byPath = folders.associateBy { it.path.lowercase(Locale.ROOT) }
    val parts = clean.split('/').filter { it.isNotBlank() }
    val result = mutableListOf(root)
    val acc = StringBuilder()
    for (part in parts) {
        if (acc.isNotEmpty()) acc.append('/')
        acc.append(part.lowercase(Locale.ROOT))
        val curPath = acc.toString()
        val label = byPath[curPath]?.name
            ?: ScanFolder.fromId(curPath)?.label
            ?: humanizeSlug(part)
        result += BreadcrumbCrumb(label = label, path = curPath)
    }
    return result
}

private fun humanizeSlug(slug: String): String =
    slug.split('-', '_')
        .filter { it.isNotBlank() }
        .joinToString(" ") { word ->
            word.replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(Locale.forLanguageTag("id-ID")) else ch.toString()
            }
        }

/** Returns direct children of [parentId], with system folders first in canonical order. */
fun childFoldersOf(
    folders: List<ScanFolderDto>,
    parentId: Long?,
): List<ScanFolderDto> =
    folders.filter { it.parentId == parentId }
        .sortedWith(
            compareBy<ScanFolderDto>(
                { !it.isSystem },
                { f ->
                    val idx = SYSTEM_ORDER.indexOf(f.slug.lowercase(Locale.ROOT))
                    if (idx >= 0) idx else Int.MAX_VALUE
                },
                { it.name.lowercase(Locale.ROOT) },
                { it.path.lowercase(Locale.ROOT) },
            ),
        )

fun folderDepth(path: String?): Int =
    path?.trim()?.trim('/')?.split('/')?.count { it.isNotBlank() } ?: 0

fun canCreateSubfolder(path: String?, maxDepth: Int = MAX_FOLDER_DEPTH): Boolean =
    folderDepth(path) < maxDepth

/**
 * Default zero-loss destination when deleting a non-empty custom folder:
 * parent folder path if nested, or `"lainnya"` if at root.
 */
fun defaultMoveDocsTarget(
    folder: ScanFolderDto,
    folders: List<ScanFolderDto>,
): String {
    val pid = folder.parentId ?: return ScanFolder.Lainnya.id
    folders.firstOrNull { it.id == pid }?.let { return it.path }
    val derived = folder.path.trim('/').substringBeforeLast('/', missingDelimiterValue = "")
    return derived.ifBlank { ScanFolder.Lainnya.id }
}

fun folderDisplayLabel(
    path: String,
    folders: List<ScanFolderDto> = emptyList(),
): String {
    val crumbs = buildBreadcrumbs(path, folders).drop(1)
    return if (crumbs.isEmpty()) path else crumbs.joinToString(" / ") { it.label }
}

/** Depth-first flattened folder tree for indented pickers in Save/Move dialogs. */
fun flattenFolderTree(folders: List<ScanFolderDto>): List<FolderTreeItem> {
    val result = mutableListOf<FolderTreeItem>()
    val visited = mutableSetOf<Long>()

    fun visit(parentId: Long?, depth: Int) {
        for (child in childFoldersOf(folders, parentId)) {
            if (!visited.add(child.id)) continue
            result += FolderTreeItem(folder = child, depth = depth)
            visit(child.id, depth + 1)
        }
    }

    visit(parentId = null, depth = 0)
    // Include any orphans defensively if server returned partial list
    for (f in folders) {
        if (visited.add(f.id)) {
            result += FolderTreeItem(folder = f, depth = (folderDepth(f.path) - 1).coerceAtLeast(0))
        }
    }
    return result
}

/** Fallback system folders when `/v1/scan-folders` has not loaded yet or is empty. */
fun defaultSystemFolders(counts: Map<String, Int> = emptyMap()): List<ScanFolderDto> =
    ScanFolder.entries.mapIndexed { idx, f ->
        ScanFolderDto(
            id = -(idx + 1).toLong(),
            name = f.label,
            slug = f.id,
            parentId = null,
            path = f.id,
            isSystem = true,
            docCount = counts[f.id] ?: 0,
            childCount = 0,
        )
    }

@Composable
internal fun rememberArsipReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
}
