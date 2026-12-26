package id.dwiki.pusatpribadi.reminder

import id.dwiki.pusatpribadi.data.remote.TaskDto
import java.time.Instant
import java.time.LocalTime
import java.time.ZonedDateTime

data class Reminder(val id: Int, val taskId: Long, val at: ZonedDateTime, val title: String, val body: String, val url: String?)

/** H-1 at 19:00 local and 3 hours before due, for open tasks only (spec §17). */
object ReminderPlanner {
    private val EVENING = LocalTime.of(19, 0)
    private const val KIND_DAY_BEFORE = 0
    private const val KIND_THREE_HOURS = 1

    fun plan(tasks: List<TaskDto>, now: ZonedDateTime): List<Reminder> = tasks
        .filter { it.status == "todo" || it.status == "overdue" }
        .flatMap { t ->
            val due = t.dueAt?.let { runCatching { Instant.parse(it).atZone(now.zone) }.getOrNull() } ?: return@flatMap emptyList()
            val time = "%02d.%02d".format(due.hour, due.minute)
            listOf(
                Reminder(id(t.id, KIND_DAY_BEFORE), t.id, due.toLocalDate().minusDays(1).atTime(EVENING).atZone(now.zone),
                    "Pengingat tugas", "Besok: ${t.title} · $time", t.url),
                Reminder(id(t.id, KIND_THREE_HOURS), t.id, due.minusHours(3), "Pengingat tugas", "3 jam lagi: ${t.title}", t.url),
            ).filter { it.at.isAfter(now) }
        }

    fun id(taskId: Long, kind: Int): Int = (taskId * 2 + kind).toInt()
}
