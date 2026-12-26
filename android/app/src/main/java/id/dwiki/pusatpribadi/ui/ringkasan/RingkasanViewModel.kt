package id.dwiki.pusatpribadi.ui.ringkasan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.dwiki.pusatpribadi.data.DuitRepository
import id.dwiki.pusatpribadi.data.Loadable
import id.dwiki.pusatpribadi.data.Period
import id.dwiki.pusatpribadi.data.TugasRepository
import id.dwiki.pusatpribadi.data.remote.GoalDto
import id.dwiki.pusatpribadi.data.remote.SummaryDto
import id.dwiki.pusatpribadi.data.remote.TransactionDto
import id.dwiki.pusatpribadi.data.remote.TaskDto
import id.dwiki.pusatpribadi.ui.tugas.JAKARTA
import id.dwiki.pusatpribadi.ui.tugas.dueOf
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt
import java.time.ZonedDateTime

data class TugasSummary(
    val openCount: Int,
    val nearest: List<TaskDto>,
    val loading: Boolean,
    val error: String?,
    val loadedOnce: Boolean = false,
)

data class DueChip(val text: String, val urgent: Boolean)

private val DAYS = mapOf(
    DayOfWeek.MONDAY to "Sen", DayOfWeek.TUESDAY to "Sel", DayOfWeek.WEDNESDAY to "Rab", DayOfWeek.THURSDAY to "Kam",
    DayOfWeek.FRIDAY to "Jum", DayOfWeek.SATURDAY to "Sab", DayOfWeek.SUNDAY to "Min",
)
private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "Mei", "Jun", "Jul", "Agu", "Sep", "Okt", "Nov", "Des")

/** Urgent (orange) when due tomorrow or earlier; otherwise a neutral date chip. */
fun dueChip(dueAt: String?, now: ZonedDateTime): DueChip {
    val due = dueAt?.let { runCatching { java.time.Instant.parse(it).atZone(now.zone) }.getOrNull() }
        ?: return DueChip("Tanpa tenggat", urgent = false)
    val today = now.toLocalDate()
    return when {
        due.isBefore(now) -> DueChip("Terlambat", true)
        due.toLocalDate() == today -> DueChip("Hari ini", true)
        due.toLocalDate() == today.plusDays(1) -> DueChip("Besok", true)
        else -> DueChip("${DAYS.getValue(due.dayOfWeek)} ${due.dayOfMonth} ${MONTHS[due.monthValue - 1]}", false)
    }
}

data class RingkasanUi(
    val greeting: String,
    val dateLabel: String,
    val summary: Loadable<SummaryDto>,
    val recent: List<TransactionDto>,
    val topGoal: GoalDto?,
    val goals: List<GoalDto> = emptyList(),
    val assets: id.dwiki.pusatpribadi.data.remote.AssetsDto? = null,
) {
    /** A cached summary is shown because the server could not be reached. */
    val offline: Boolean get() = summary.stale
}

/** 04–10 pagi, 11–14 siang, 15–17 sore, otherwise malam. */
fun greetingFor(hour: Int, name: String = "Dwiki"): String {
    val base = when (hour) {
        in 4..10 -> "Selamat pagi"
        in 11..14 -> "Selamat siang"
        in 15..17 -> "Selamat sore"
        else -> "Selamat malam"
    }
    val clean = name.trim()
    return if (clean.isEmpty()) base else "$base, $clean"
}

private val DAY_NAMES = listOf("Senin", "Selasa", "Rabu", "Kamis", "Jumat", "Sabtu", "Minggu")
private val MONTH_NAMES = listOf("Januari", "Februari", "Maret", "April", "Mei", "Juni", "Juli", "Agustus",
    "September", "Oktober", "November", "Desember")

fun dateLabelFor(d: LocalDate): String = "${DAY_NAMES[d.dayOfWeek.value - 1]}, ${d.dayOfMonth} ${MONTH_NAMES[d.monthValue - 1]}"

/** "12% dari Nov"; the direction is drawn as an arrow next to it. Null when there is nothing to compare. */
fun changeChipText(pct: Double?, previousStart: String): String? {
    pct ?: return null
    val month = runCatching { MONTHS[LocalDate.parse(previousStart).monthValue - 1] }.getOrNull() ?: return null
    return "${abs(pct).roundToInt()}% dari $month"
}

class RingkasanViewModel(
    private val repo: TugasRepository,
    private val duit: DuitRepository? = null,
    private val now: () -> ZonedDateTime = { ZonedDateTime.now(JAKARTA) },
) : ViewModel() {
    private val _tugas = MutableStateFlow<TugasSummary?>(null)
    val tugas: StateFlow<TugasSummary?> = _tugas.asStateFlow()

    private val _ui = MutableStateFlow(
        RingkasanUi(greetingFor(now().hour), dateLabelFor(now().toLocalDate()),
            Loadable(null, loading = duit != null, error = null), emptyList(), null),
    )
    val ui: StateFlow<RingkasanUi> = _ui.asStateFlow()

    private var loading: Job? = null

    /** Called when the screen resumes, so ticks made in the Tugas tab show here too. */
    fun refresh() {
        loading?.cancel()
        val t = now()
        _ui.update { it.copy(greeting = greetingFor(t.hour), dateLabel = dateLabelFor(t.toLocalDate())) }
        loading = viewModelScope.launch {
            launch {
                repo.open().collect { l ->
                    val loadedOnce = !l.loading || l.data != null || (_tugas.value?.loadedOnce == true)
                    if (l.data == null && _tugas.value != null) {
                        _tugas.update { it?.copy(loading = l.loading, error = l.error, loadedOnce = loadedOnce) }
                        return@collect
                    }
                    val open = l.data.orEmpty()
                    val zone = now().zone
                    val nearest = open.sortedWith(compareBy(nullsLast()) { dueOf(it, zone) }).take(2)
                    _tugas.value = TugasSummary(open.size, nearest, l.loading, l.error, loadedOnce = loadedOnce)
                }
            }
            val d = duit ?: return@launch
            launch {
                d.summary(Period.MONTH, t.toLocalDate()).collect { l ->
                    _ui.update { it.copy(summary = l.copy(data = l.data ?: it.summary.data)) }
                }
            }
            launch { d.assets().collect { l -> l.data?.let { a -> _ui.update { it.copy(assets = a) } } } }
            launch { d.recent(3).collect { l -> l.data?.let { r -> _ui.update { it.copy(recent = r.take(3)) } } } }
            launch {
                d.goals().collect { l ->
                    l.data?.let { g ->
                        val live = g.filter { !it.archived }
                        _ui.update { it.copy(topGoal = live.maxByOrNull { it.status.pct }, goals = live) }
                    }
                }
            }
        }
    }
}
