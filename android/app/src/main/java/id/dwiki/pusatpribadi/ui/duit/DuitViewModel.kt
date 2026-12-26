package id.dwiki.pusatpribadi.ui.duit

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.dwiki.pusatpribadi.data.DuitRepository
import id.dwiki.pusatpribadi.data.Loadable
import id.dwiki.pusatpribadi.data.Period
import id.dwiki.pusatpribadi.data.remote.AssetsDto
import id.dwiki.pusatpribadi.data.remote.GoalDto
import id.dwiki.pusatpribadi.data.remote.InvestmentsDto
import id.dwiki.pusatpribadi.data.remote.SummaryDto
import id.dwiki.pusatpribadi.data.remote.TransactionDto
import id.dwiki.pusatpribadi.ui.tugas.JAKARTA
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.roundToInt

data class DayGroup(
    val label: String,
    val total: Long,
    val items: List<TransactionDto>,
    val income: Long = 0L,
    val monthKey: String = "",
)

enum class FlowMode(val label: String) { Keluar("Pengeluaran"), Masuk("Pemasukan"), Selisih("Selisih") }

data class DuitUi(
    val period: Period = Period.MONTH,
    val mode: FlowMode = FlowMode.Keluar,
    /** Any day inside the shown period; today while on the current period. */
    val anchor: LocalDate = LocalDate.now(JAKARTA),
    val isCurrent: Boolean = true,
    val selectedBucket: Int? = null,
    val bucketTx: Loadable<List<TransactionDto>> = Loadable(emptyList(), loading = false, error = null),
    val expandedCategory: String? = null,
    val categoryTx: Loadable<List<TransactionDto>> = Loadable(emptyList(), loading = false, error = null),
    val summary: Loadable<SummaryDto> = Loadable(null, loading = true, error = null),
    val goals: List<GoalDto> = emptyList(),
    val investments: InvestmentsDto? = null,
    val assets: AssetsDto? = null,
    val transactions: List<TransactionDto> = emptyList(),
    val canLoadMore: Boolean = false,
    val loadingMore: Boolean = false,
    val message: String? = null,
    /** Non-blank while searching; the list then shows [searchResults] instead of the period. */
    val query: String = "",
    val searchResults: List<TransactionDto>? = null,
) {
    val reviewCount: Int get() = summary.data?.needsReview ?: 0
    val offline: Boolean get() = summary.stale
}

private val SHORT_DAYS = listOf("Sen", "Sel", "Rab", "Kam", "Jum", "Sab", "Min")
private val SHORT_MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "Mei", "Jun", "Jul", "Agu", "Sep", "Okt", "Nov", "Des")
val MONTH_NAMES = listOf("Januari", "Februari", "Maret", "April", "Mei", "Juni", "Juli", "Agustus",
    "September", "Oktober", "November", "Desember")

fun dayLabel(d: LocalDate, today: LocalDate): String = when {
    d == today -> "Hari ini"
    d == today.minusDays(1) -> "Kemarin"
    d.year != today.year -> "${SHORT_DAYS[d.dayOfWeek.value - 1]}, ${d.dayOfMonth} ${SHORT_MONTHS[d.monthValue - 1]} ${d.year}"
    else -> "${SHORT_DAYS[d.dayOfWeek.value - 1]}, ${d.dayOfMonth} ${SHORT_MONTHS[d.monthValue - 1]}"
}

/** Newest first, grouped by WIB date; totals count spending & income separately (transfers excluded). */
fun groupByDay(txs: List<TransactionDto>, now: ZonedDateTime): List<DayGroup> {
    val today = now.toLocalDate()
    fun dateOf(t: TransactionDto) = runCatching { Instant.parse(t.occurredAt).atZone(now.zone).toLocalDate() }.getOrDefault(today)
    return txs.sortedByDescending { it.occurredAt }.groupBy(::dateOf).map { (d, items) ->
        DayGroup(
            label = dayLabel(d, today),
            total = items.filter { it.kind == "spending" }.sumOf { it.amountIdr },
            items = items,
            income = items.filter { it.kind == "income" }.sumOf { it.amountIdr },
            monthKey = "${MONTH_NAMES[d.monthValue - 1]} ${d.year}",
        )
    }
}

fun periodStart(p: Period, d: LocalDate): LocalDate = when (p) {
    Period.YEAR -> LocalDate.of(d.year, 1, 1)
    Period.MONTH -> d.withDayOfMonth(1)
    Period.WEEK -> d.minusDays((d.dayOfWeek.value - 1).toLong())
}

fun periodEnd(p: Period, d: LocalDate): LocalDate = when (p) {
    Period.YEAR -> LocalDate.of(d.year, 12, 31)
    Period.MONTH -> d.withDayOfMonth(d.lengthOfMonth())
    Period.WEEK -> periodStart(p, d).plusDays(6)
}

/** "2026", "Desember 2026", or for a week "8–14 Des" / "30 Nov–6 Des". */
fun periodLabel(p: Period, d: LocalDate): String = when (p) {
    Period.YEAR -> d.year.toString()
    Period.MONTH -> "${MONTH_NAMES[d.monthValue - 1]} ${d.year}"
    Period.WEEK -> {
        val a = periodStart(p, d)
        val b = periodEnd(p, d)
        if (a.month == b.month) "${a.dayOfMonth}–${b.dayOfMonth} ${SHORT_MONTHS[b.monthValue - 1]}"
        else "${a.dayOfMonth} ${SHORT_MONTHS[a.monthValue - 1]}–${b.dayOfMonth} ${SHORT_MONTHS[b.monthValue - 1]}"
    }
}

/** "Naik 12% dari November" / "Naik 12% dari 2025"; under 1% reads as unchanged. */
fun changeLine(pct: Double?, previousStart: String, period: Period = Period.MONTH): String? {
    pct ?: return null
    val prevDate = runCatching { LocalDate.parse(previousStart) }.getOrNull() ?: return null
    val target = if (period == Period.YEAR) prevDate.year.toString() else MONTH_NAMES[prevDate.monthValue - 1]
    val rounded = abs(pct).roundToInt()
    return when {
        rounded == 0 -> "Sama seperti $target"
        pct > 0 -> "Naik $rounded% dari $target"
        else -> "Turun $rounded% dari $target"
    }
}

class DuitViewModel(
    private val repo: DuitRepository,
    private val searchDebounceMs: Long = 300L,
    private val now: () -> ZonedDateTime = { ZonedDateTime.now(JAKARTA) },
) : ViewModel() {
    private val _ui = MutableStateFlow(DuitUi(anchor = now().toLocalDate()))
    val ui: StateFlow<DuitUi> = _ui.asStateFlow()
    fun nowTime(): ZonedDateTime = now()

    private var loading: Job? = null
    private var summaryJob: Job? = null
    private var txJob: Job? = null
    private var bucketJob: Job? = null
    private var categoryJob: Job? = null
    private var searchJob: Job? = null

    /** Debounced all-history search; blank brings the period list back. */
    fun search(q: String) {
        searchJob?.cancel()
        val text = q.trim()
        _ui.update { it.copy(query = q, searchResults = if (text.isEmpty()) null else it.searchResults) }
        if (text.isEmpty()) return
        searchJob = viewModelScope.launch {
            if (searchDebounceMs > 0L) delay(searchDebounceMs)
            repo.searchTransactions(text.take(80), PAGE)
                .onSuccess { rows -> _ui.update { it.copy(searchResults = rows) } }
                .onFailure { e -> _ui.update { it.copy(searchResults = emptyList(), message = e.message) } }
        }
    }

    /** Owner's correction of one wallet (spec §6): stored as an adjustment, then balances reload. */
    fun setAssetBalance(name: String, balanceIdr: Long) {
        viewModelScope.launch {
            repo.setAssetBalance(name, balanceIdr)
                .onSuccess { repo.assets().collect { l -> l.data?.let { v -> _ui.update { it.copy(assets = v) } } } }
                .onFailure { e -> _ui.update { it.copy(message = e.message) } }
        }
    }

    fun refresh() {
        loading?.cancel()
        loadSummary()
        loadTransactions()
        loading = viewModelScope.launch {
            launch { repo.goals().collect { l -> l.data?.let { g -> _ui.update { it.copy(goals = g.filter { !it.archived }) } } } }
            launch { repo.investments().collect { l -> l.data?.let { v -> _ui.update { it.copy(investments = v) } } } }
            launch { repo.assets().collect { l -> l.data?.let { v -> _ui.update { it.copy(assets = v) } } } }
        }
    }

    fun setPeriod(p: Period) {
        if (p == _ui.value.period) return
        _ui.update { it.copy(period = p, summary = Loadable(null, loading = true, error = null)) }
        goTo(now().toLocalDate())
    }

    fun openMonth(year: Int, month: Int) {
        _ui.update { it.copy(period = Period.MONTH, summary = Loadable(null, loading = true, error = null)) }
        goTo(LocalDate.of(year, month, 1))
    }

    fun setMode(m: FlowMode) {
        if (m == _ui.value.mode) return
        clearDetails()
        _ui.update { it.copy(mode = m) }
    }

    fun prevPeriod() {
        val s = _ui.value
        val start = periodStart(s.period, s.anchor)
        goTo(
            when (s.period) {
                Period.YEAR -> start.minusYears(1)
                Period.MONTH -> start.minusMonths(1)
                Period.WEEK -> start.minusWeeks(1)
            },
        )
    }

    /** No-op on the current period: the future has nothing to show. */
    fun nextPeriod() {
        val s = _ui.value
        val start = periodStart(s.period, s.anchor)
        val next = when (s.period) {
            Period.YEAR -> start.plusYears(1)
            Period.MONTH -> start.plusMonths(1)
            Period.WEEK -> start.plusWeeks(1)
        }
        if (next.isAfter(now().toLocalDate())) return
        goTo(next)
    }

    fun goToday() = goTo(now().toLocalDate())

    private fun goTo(day: LocalDate) {
        val today = now().toLocalDate()
        val p = _ui.value.period
        val current = periodStart(p, day) == periodStart(p, today)
        val anchor = if (current) today else day
        if (anchor == _ui.value.anchor && _ui.value.summary.data != null) return
        clearDetails()
        _ui.update { it.copy(anchor = anchor, isCurrent = current) }
        loadSummary()
        loadTransactions()
    }

    /** First and last day the summary counts (up to today on the current period). */
    private fun shownRange(): Pair<LocalDate, LocalDate> {
        val s = _ui.value
        return periodStart(s.period, s.anchor) to if (s.isCurrent) now().toLocalDate() else periodEnd(s.period, s.anchor)
    }

    private fun clearDetails() {
        bucketJob?.cancel()
        categoryJob?.cancel()
        _ui.update {
            it.copy(selectedBucket = null, bucketTx = Loadable(emptyList(), loading = false, error = null),
                expandedCategory = null, categoryTx = Loadable(emptyList(), loading = false, error = null))
        }
    }

    /** Tapping a bar opens its transactions; tapping it again closes them. */
    fun selectBucket(index: Int, start: String, end: String) {
        bucketJob?.cancel()
        if (_ui.value.selectedBucket == index) {
            _ui.update { it.copy(selectedBucket = null) }
            return
        }
        val from = runCatching { LocalDate.parse(start) }.getOrNull() ?: return
        val to = runCatching { LocalDate.parse(end) }.getOrNull() ?: return
        val mode = _ui.value.mode
        _ui.update { it.copy(selectedBucket = index, bucketTx = Loadable(emptyList(), loading = true, error = null)) }
        bucketJob = viewModelScope.launch {
            val kinds = when (mode) {
                FlowMode.Keluar -> listOf("spending")
                FlowMode.Masuk -> listOf("income")
                FlowMode.Selisih -> listOf("spending", "income")
            }
            val parts = kinds.map { k -> repo.transactionsIn(from, to, kind = k) }
            val error = parts.firstNotNullOfOrNull { it.exceptionOrNull() }
            val rows = parts.flatMap { it.getOrNull().orEmpty() }.sortedByDescending { it.occurredAt }
            _ui.update { it.copy(bucketTx = Loadable(rows, loading = false, error = error?.message)) }
        }
    }

    /** Expands a category row with its latest five transactions in the shown period. */
    fun toggleCategory(name: String) {
        categoryJob?.cancel()
        if (_ui.value.expandedCategory == name) {
            _ui.update { it.copy(expandedCategory = null) }
            return
        }
        val (from, to) = shownRange()
        val kind = if (_ui.value.mode == FlowMode.Masuk) "income" else "spending"
        _ui.update { it.copy(expandedCategory = name, categoryTx = Loadable(emptyList(), loading = true, error = null)) }
        categoryJob = viewModelScope.launch {
            val r = repo.transactionsIn(from, to, kind = kind, category = name, limit = 5)
            _ui.update { it.copy(categoryTx = Loadable(r.getOrNull().orEmpty(), loading = false, error = r.exceptionOrNull()?.message)) }
        }
    }

    private fun loadSummary() {
        summaryJob?.cancel()
        val s = _ui.value
        summaryJob = viewModelScope.launch {
            repo.summary(s.period, s.anchor, current = s.isCurrent).collect { l ->
                _ui.update { it.copy(summary = l.copy(data = l.data ?: it.summary.data)) }
            }
        }
    }

    private fun loadTransactions() {
        txJob?.cancel()
        val s = _ui.value
        txJob = viewModelScope.launch {
            if (s.isCurrent && s.period == Period.MONTH) {
                repo.recent(PAGE).collect { l ->
                    l.data?.let { r -> _ui.update { it.copy(transactions = r, canLoadMore = r.size >= PAGE) } }
                }
            } else {
                val (from, to) = shownRange()
                repo.transactionsIn(from, to, limit = 200).onSuccess { rows ->
                    _ui.update { it.copy(transactions = rows, canLoadMore = false) }
                }
            }
        }
    }

    fun loadMore() {
        val s = _ui.value
        if (!s.canLoadMore || s.loadingMore) return
        _ui.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            repo.transactionsPage(beforeId = s.transactions.lastOrNull()?.id, limit = PAGE)
                .onSuccess { page ->
                    _ui.update { it.copy(transactions = it.transactions + page, canLoadMore = page.size >= PAGE, loadingMore = false) }
                }
                .onFailure { e -> _ui.update { it.copy(loadingMore = false, message = e.message) } }
        }
    }

    companion object { const val PAGE = 50 }
}
