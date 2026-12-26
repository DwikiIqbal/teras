package id.dwiki.pusatpribadi.ui.tugas

import id.dwiki.pusatpribadi.data.remote.TaskDto
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class TugasViewModelTest {
    private val wib = ZoneId.of("Asia/Jakarta")
    private val now = ZonedDateTime.of(2026, 12, 11, 10, 0, 0, 0, wib) // Friday

    private fun task(id: Long, dueWib: String?, status: String = "todo") = TaskDto(
        id = id, title = "T$id", type = "assignment", status = status, label = "IFLab",
        dueAt = dueWib?.let { ZonedDateTime.parse("${it}+07:00[Asia/Jakarta]").toInstant().toString() },
    )

    @Test
    fun groupsByDeadlineWithOverdueFirst() {
        val tasks = listOf(
            task(1, "2026-12-20T23:59"),
            task(2, null),
            task(3, "2026-12-13T13:00"),
            task(4, "2026-12-12T09:00"),
            task(5, "2026-12-11T13:00"),
            task(6, "2026-12-10T23:59", status = "overdue"),
        )
        val groups = groupTasks(tasks, now)
        assertEquals(
            listOf("Terlambat", "Hari ini", "Besok", "Minggu ini", "Nanti", "Tanpa tenggat"),
            groups.map { it.title },
        )
        assertEquals(listOf(listOf(6L), listOf(5L), listOf(4L), listOf(3L), listOf(1L), listOf(2L)),
            groups.map { g -> g.items.map { it.id } })
    }

    @Test
    fun todoPastDueCountsAsLate() {
        val groups = groupTasks(listOf(task(1, "2026-12-11T09:00")), now)
        assertEquals("Terlambat", groups.single().title)
    }

    @Test
    fun emptyGroupsAreDropped() {
        assertEquals(listOf("Besok"), groupTasks(listOf(task(1, "2026-12-12T09:00")), now).map { it.title })
    }

    @Test
    fun formatsDueTime() {
        assertEquals("13.00", formatDue(task(1, "2026-12-11T13:00").dueAt, now))
        assertEquals("Sen 14 Des 23.59", formatDue(task(1, "2026-12-14T23:59").dueAt, now))
        assertEquals("", formatDue(null, now))
    }
}
