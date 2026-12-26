package id.dwiki.pusatpribadi.reminder

import id.dwiki.pusatpribadi.data.remote.TaskDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ReminderPlannerTest {
    private val wib = ZoneId.of("Asia/Jakarta")
    private val now = ZonedDateTime.of(2026, 12, 11, 10, 0, 0, 0, wib)

    private fun at(d: Int, h: Int, m: Int = 0) = ZonedDateTime.of(2026, 12, d, h, m, 0, 0, wib)

    private fun task(id: Long, due: ZonedDateTime?, status: String = "todo", title: String = "Laporan") = TaskDto(
        id = id, title = title, type = "assignment", status = status, label = "IFLab",
        dueAt = due?.toInstant()?.toString(), url = "https://x/$id",
    )

    @Test
    fun dayBeforeAtSevenAndThreeHoursBefore() {
        val r = ReminderPlanner.plan(listOf(task(5, at(12, 13))), now)
        assertEquals(listOf(at(11, 19), at(12, 10)), r.map { it.at })
        assertEquals(listOf(10, 11), r.map { it.id })
        assertEquals("Besok: Laporan · 13.00", r[0].body)
        assertEquals("3 jam lagi: Laporan", r[1].body)
        assertTrue(r.all { it.taskId == 5L })
    }

    @Test
    fun pastReminderTimesAreDropped() {
        assertEquals(emptyList<Reminder>(), ReminderPlanner.plan(listOf(task(1, at(11, 12))), now))
    }

    @Test
    fun onlyOpenTasksWithDeadlines() {
        val r = ReminderPlanner.plan(
            listOf(task(1, at(13, 13), status = "submitted"), task(2, at(13, 13), status = "done"), task(3, null)),
            now,
        )
        assertEquals(emptyList<Reminder>(), r)
    }

    @Test
    fun movedDeadlineKeepsIdsWithNewTimes() {
        val before = ReminderPlanner.plan(listOf(task(7, at(12, 13))), now)
        val after = ReminderPlanner.plan(listOf(task(7, at(15, 9))), now)
        assertEquals(before.map { it.id }, after.map { it.id })
        assertEquals(listOf(at(14, 19), at(15, 6)), after.map { it.at })
    }
}
