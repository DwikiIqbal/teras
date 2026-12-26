package id.dwiki.pusatpribadi.ui.tugas

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.dwiki.pusatpribadi.data.Loadable
import id.dwiki.pusatpribadi.data.TugasRepository
import id.dwiki.pusatpribadi.data.remote.TaskDto
import id.dwiki.pusatpribadi.data.remote.TaskPreviewDto
import id.dwiki.pusatpribadi.data.remote.TaskSourceDto
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

val JAKARTA: ZoneId = ZoneId.of("Asia/Jakarta")

data class TaskGroup(val title: String, val items: List<TaskDto>)

private val DAYS = mapOf(
    DayOfWeek.MONDAY to "Sen", DayOfWeek.TUESDAY to "Sel", DayOfWeek.WEDNESDAY to "Rab", DayOfWeek.THURSDAY to "Kam",
    DayOfWeek.FRIDAY to "Jum", DayOfWeek.SATURDAY to "Sab", DayOfWeek.SUNDAY to "Min",
)
private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "Mei", "Jun", "Jul", "Agu", "Sep", "Okt", "Nov", "Des")

fun dueOf(task: TaskDto, zone: ZoneId): ZonedDateTime? =
    task.dueAt?.let { runCatching { Instant.parse(it).atZone(zone) }.getOrNull() }

/** "13.00" when due today, otherwise (or when [full]) "Sen 14 Des 23.59". */
fun formatDue(dueAt: String?, now: ZonedDateTime, full: Boolean = false): String {
    val due = dueAt?.let { runCatching { Instant.parse(it).atZone(now.zone) }.getOrNull() } ?: return ""
    val time = "%02d.%02d".format(due.hour, due.minute)
    if (!full && due.toLocalDate() == now.toLocalDate()) return time
    return "${DAYS.getValue(due.dayOfWeek)} ${due.dayOfMonth} ${MONTHS[due.monthValue - 1]} $time"
}

/** Terlambat, Hari ini, Besok, Minggu ini (until Sunday), Nanti, Tanpa tenggat — empty groups dropped. */
fun groupTasks(tasks: List<TaskDto>, now: ZonedDateTime): List<TaskGroup> {
    val today = now.toLocalDate()
    val sunday = today.plusDays((7 - today.dayOfWeek.value).toLong())
    val buckets = linkedMapOf<String, MutableList<Pair<TaskDto, ZonedDateTime?>>>(
        "Terlambat" to mutableListOf(), "Hari ini" to mutableListOf(), "Besok" to mutableListOf(),
        "Minggu ini" to mutableListOf(), "Nanti" to mutableListOf(), "Tanpa tenggat" to mutableListOf(),
    )
    for (t in tasks) {
        val due = dueOf(t, now.zone)
        val key = when {
            t.status == "overdue" || (due != null && due.isBefore(now)) -> "Terlambat"
            due == null -> "Tanpa tenggat"
            due.toLocalDate() == today -> "Hari ini"
            due.toLocalDate() == today.plusDays(1) -> "Besok"
            !due.toLocalDate().isAfter(sunday) -> "Minggu ini"
            else -> "Nanti"
        }
        buckets.getValue(key).add(t to due)
    }
    return buckets.filterValues { it.isNotEmpty() }.map { (title, items) ->
        TaskGroup(title, items.sortedWith(compareBy(nullsLast()) { it.second }).map { it.first })
    }
}

data class TugasUi(
    val open: Loadable<List<TaskDto>> = Loadable(null, loading = true, error = null),
    val done: Loadable<List<TaskDto>> = Loadable(null, loading = false, error = null),
    val sources: Loadable<List<TaskSourceDto>> = Loadable(null, loading = false, error = null),
    val message: String? = null,
)

class TugasViewModel(
    private val repo: TugasRepository,
    private val onTasksChanged: () -> Unit = {},
) : ViewModel() {
    private val _ui = MutableStateFlow(TugasUi())
    val ui: StateFlow<TugasUi> = _ui.asStateFlow()

    private var loading: Job? = null

    /** Called when the screen resumes; a newer refresh cancels the older one so a stale list never wins. */
    fun refresh() {
        loading?.cancel()
        loading = viewModelScope.launch {
            launch { repo.open().collect { l -> _ui.update { it.copy(open = l) } } }
            launch { repo.done().collect { l -> _ui.update { it.copy(done = l) } } }
            launch { repo.sources().collect { l -> _ui.update { it.copy(sources = l) } } }
        }
    }

    fun segarkan(sourceId: Long) = viewModelScope.launch {
        repo.syncTaskSource(sourceId)
            .onSuccess { refresh(); onTasksChanged() }
            .onFailure { e -> _ui.update { it.copy(message = e.message) } }
    }

    suspend fun preview(text: String): Result<TaskPreviewDto> = repo.previewTask(text)

    fun add(preview: TaskPreviewDto) = viewModelScope.launch {
        repo.createTask(preview)
            .onSuccess { refresh(); onTasksChanged() }
            .onFailure { e -> _ui.update { it.copy(message = e.message) } }
    }

    fun setDone(task: TaskDto, done: Boolean) = viewModelScope.launch {
        repo.setDone(task.id, done)
            .onSuccess { refresh(); onTasksChanged() }
            .onFailure { e -> _ui.update { it.copy(message = e.message) } }
    }

    fun delete(task: TaskDto) = viewModelScope.launch {
        repo.deleteTask(task.id)
            .onSuccess { refresh(); onTasksChanged() }
            .onFailure { e -> _ui.update { it.copy(message = e.message) } }
    }

    fun clearMessage() = _ui.update { it.copy(message = null) }
}
