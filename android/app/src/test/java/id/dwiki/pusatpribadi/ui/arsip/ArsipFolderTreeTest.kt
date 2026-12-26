package id.dwiki.pusatpribadi.ui.arsip

import id.dwiki.pusatpribadi.data.remote.ScanFolderDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArsipFolderTreeTest {

    private val sampleFolders = listOf(
        ScanFolderDto(id = 1, name = "Tugas", slug = "tugas", parentId = null, path = "tugas", isSystem = true, docCount = 2, childCount = 2),
        ScanFolderDto(id = 2, name = "Berkas", slug = "berkas", parentId = null, path = "berkas", isSystem = true, docCount = 1, childCount = 0),
        ScanFolderDto(id = 3, name = "Pribadi", slug = "pribadi", parentId = null, path = "pribadi", isSystem = true, docCount = 0, childCount = 0),
        ScanFolderDto(id = 4, name = "Lainnya", slug = "lainnya", parentId = null, path = "lainnya", isSystem = true, docCount = 0, childCount = 0),
        ScanFolderDto(id = 10, name = "Proyek", slug = "proyek", parentId = null, path = "proyek", isSystem = false, docCount = 1, childCount = 0),
        ScanFolderDto(id = 11, name = "Akuntansi Lanjut A", slug = "akuntansi-lanjut-a", parentId = 1, path = "tugas/akuntansi-lanjut-a", isSystem = false, docCount = 3, childCount = 1),
        ScanFolderDto(id = 12, name = "Basis Data", slug = "basis-data", parentId = 1, path = "tugas/basis-data", isSystem = false, docCount = 0, childCount = 0),
        ScanFolderDto(id = 13, name = "UTS", slug = "uts", parentId = 11, path = "tugas/akuntansi-lanjut-a/uts", isSystem = false, docCount = 1, childCount = 0),
    )

    @Test
    fun buildBreadcrumbsBuildsFullPathFromSlugWhenFoldersEmpty() {
        val crumbs = buildBreadcrumbs("tugas/akuntansi-lanjut-a")
        assertEquals(
            listOf(
                BreadcrumbCrumb("Arsip", null),
                BreadcrumbCrumb("Tugas", "tugas"),
                BreadcrumbCrumb("Akuntansi Lanjut A", "tugas/akuntansi-lanjut-a"),
            ),
            crumbs,
        )
    }

    @Test
    fun buildBreadcrumbsUsesServerFolderNamesWhenAvailable() {
        val custom = sampleFolders + ScanFolderDto(
            id = 14,
            name = "PPh 21 & 23",
            slug = "pph-21-23",
            parentId = 11,
            path = "tugas/akuntansi-lanjut-a/pph-21-23",
            isSystem = false,
        )
        val crumbs = buildBreadcrumbs("tugas/akuntansi-lanjut-a/pph-21-23", custom)
        assertEquals(
            listOf("Arsip", "Tugas", "Akuntansi Lanjut A", "PPh 21 & 23"),
            crumbs.map { it.label },
        )
        assertEquals(
            listOf(null, "tugas", "tugas/akuntansi-lanjut-a", "tugas/akuntansi-lanjut-a/pph-21-23"),
            crumbs.map { it.path },
        )
    }

    @Test
    fun buildBreadcrumbsForRootReturnsSingleArsipCrumb() {
        assertEquals(listOf(BreadcrumbCrumb("Arsip", null)), buildBreadcrumbs(null))
        assertEquals(listOf(BreadcrumbCrumb("Arsip", null)), buildBreadcrumbs(""))
    }

    @Test
    fun childFoldersOfFiltersRootAndDirectChildrenOnly() {
        val roots = childFoldersOf(sampleFolders, parentId = null)
        assertEquals(listOf("tugas", "berkas", "pribadi", "lainnya", "proyek"), roots.map { it.path })

        val tugasChildren = childFoldersOf(sampleFolders, parentId = 1L)
        assertEquals(listOf("tugas/akuntansi-lanjut-a", "tugas/basis-data"), tugasChildren.map { it.path })

        val akuntansiChildren = childFoldersOf(sampleFolders, parentId = 11L)
        assertEquals(listOf("tugas/akuntansi-lanjut-a/uts"), akuntansiChildren.map { it.path })
    }

    @Test
    fun depthLimitEnforcesMaxFiveLevels() {
        assertEquals(0, folderDepth(null))
        assertEquals(1, folderDepth("tugas"))
        assertEquals(5, folderDepth("a/b/c/d/e"))
        assertTrue(canCreateSubfolder("a/b/c/d"))
        assertFalse(canCreateSubfolder("a/b/c/d/e"))
    }

    @Test
    fun defaultMoveDocsTargetUsesParentOrLainnyaForRoot() {
        val nested = sampleFolders.first { it.id == 13L }
        assertEquals("tugas/akuntansi-lanjut-a", defaultMoveDocsTarget(nested, sampleFolders))

        val rootCustom = sampleFolders.first { it.id == 10L }
        assertEquals("lainnya", defaultMoveDocsTarget(rootCustom, sampleFolders))
    }

    @Test
    fun flattenFolderTreeOrdersDepthFirstWithIndentationDepth() {
        val flat = flattenFolderTree(sampleFolders)
        assertEquals(
            listOf(
                "tugas" to 0,
                "tugas/akuntansi-lanjut-a" to 1,
                "tugas/akuntansi-lanjut-a/uts" to 2,
                "tugas/basis-data" to 1,
                "berkas" to 0,
                "pribadi" to 0,
                "lainnya" to 0,
                "proyek" to 0,
            ),
            flat.map { it.folder.path to it.depth },
        )
    }
}
