package id.dwiki.pusatpribadi.ui.entry

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.dwiki.pusatpribadi.data.DuitRepository
import id.dwiki.pusatpribadi.data.remote.EntryRequest
import id.dwiki.pusatpribadi.data.remote.GoalDto
import id.dwiki.pusatpribadi.data.remote.NoteSuggestionDto
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.LocalDate

const val AMOUNT_UNREADABLE = "Nominal tidak terbaca"

private val AMOUNT = Regex("""^(\d+(?:[.,]\d+)*)(rb|ribu|k|jt|juta)?$""")

/** "15rb", "1,5jt", "Rp1.500.000", "250000" → rupiah; null when unreadable or zero. */
fun parseAmountInput(raw: String): Long? {
    val s = raw.lowercase().replace(" ", "").removePrefix("rp")
    val m = AMOUNT.matchEntire(s) ?: return null
    val (num, suffix) = m.destructured
    val value = when (suffix) {
        "" -> num.replace(".", "").replace(",", "").toBigDecimalOrNull()
        else -> {
            val mult = if (suffix == "jt" || suffix == "juta") 1_000_000L else 1_000L
            num.replace(",", ".").toBigDecimalOrNull()?.multiply(BigDecimal(mult))
        }
    } ?: return null
    return runCatching { value.longValueExact() }.getOrNull()?.takeIf { it > 0 }
}

data class QuickUi(
    val busy: Boolean = false,
    val message: String? = null,
    val saved: Boolean = false,
    val goals: List<GoalDto> = emptyList(),
    val wallets: List<String> = emptyList(),
    val spendingCategories: List<String> = emptyList(),
    val incomeCategories: List<String> = emptyList(),
    val suggestions: List<NoteSuggestionDto> = emptyList(),
)

/** A tapped suggestion fills the note; its category only applies when the user has not picked one. */
fun categoryAfterSuggestion(s: NoteSuggestionDto, picked: String?): String? = picked ?: s.category

const val SAME_WALLET = "Dompet asal dan tujuan harus berbeda"

/** The Catat sheet: Pengeluaran / Pemasukan / Transfer forms, quick text, Bibit, Reptil, Setor goal. */
class QuickEntryViewModel(
    private val repo: DuitRepository,
    private val suggestDebounceMs: Long = 250L,
) : ViewModel() {
    private val _ui = MutableStateFlow(QuickUi())
    val ui: StateFlow<QuickUi> = _ui.asStateFlow()

    fun clearMessage() = _ui.update { it.copy(message = null) }

    private var suggestJob: Job? = null

    /** kind "spending" or "income"; null (other tabs) or under 2 chars clears. Offline/failed = no chips, no error. */
    fun suggest(prefix: String, kind: String?) {
        suggestJob?.cancel()
        val p = prefix.trim()
        if (kind == null || p.length < 2) return clearSuggestions()
        suggestJob = viewModelScope.launch {
            if (suggestDebounceMs > 0L) delay(suggestDebounceMs)
            repo.noteSuggestions(p, kind)
                .onSuccess { list -> _ui.update { it.copy(suggestions = list.take(3)) } }
                .onFailure { _ui.update { it.copy(suggestions = emptyList()) } }
        }
    }

    fun clearSuggestions() {
        suggestJob?.cancel()
        _ui.update { it.copy(suggestions = emptyList()) }
    }

    fun loadGoals() {
        viewModelScope.launch {
            repo.goals().collect { l -> l.data?.let { g -> _ui.update { it.copy(goals = g.filter { x -> x.type == "saving" && !x.archived }) } } }
        }
    }

    fun loadOptions() {
        viewModelScope.launch {
            repo.wallets().onSuccess { w -> _ui.update { it.copy(wallets = w.map { x -> x.name }) } }
            repo.categories("spending").onSuccess { c -> _ui.update { it.copy(spendingCategories = c.map { x -> x.name }) } }
            repo.categories("income").onSuccess { c -> _ui.update { it.copy(incomeCategories = c.map { x -> x.name }) } }
        }
    }

    /** direction "out" (Pengeluaran) or "in" (Pemasukan); category null = let the server pick. */
    fun saveFlow(direction: String, amount: String, note: String, wallet: String?, category: String?, date: LocalDate?) =
        withAmount(amount) {
            EntryRequest(type = "cash", amountIdr = it, direction = direction, date = date?.toString(),
                note = note.trim().ifEmpty { null }, wallet = wallet, category = category)
        }

    fun saveTransfer(from: String, to: String, amount: String, date: LocalDate?, note: String) {
        if (from == to) return _ui.update { it.copy(message = SAME_WALLET) }
        withAmount(amount) {
            EntryRequest(type = "transfer", amountIdr = it, date = date?.toString(), note = note.trim().ifEmpty { null },
                fromWallet = from, toWallet = to)
        }
    }

    fun cash(text: String) {
        if (text.isBlank()) return
        post(EntryRequest(type = "cash", text = text.trim()))
    }

    fun bibit(amount: String) = withAmount(amount) { EntryRequest(type = "bibit_snapshot", amountIdr = it) }

    /** type: reptile_cash_capital, reptile_cash_profit or reptile_stock. */
    fun reptile(type: String, amount: String) = withAmount(amount) { EntryRequest(type = type, amountIdr = it) }

    fun goal(goalId: Long, amount: String) = withAmount(amount) { EntryRequest(type = "goal_contribution", amountIdr = it, goalId = goalId) }

    private fun withAmount(raw: String, build: (Long) -> EntryRequest) {
        val v = parseAmountInput(raw) ?: return _ui.update { it.copy(message = AMOUNT_UNREADABLE) }
        post(build(v))
    }

    private fun post(body: EntryRequest) {
        _ui.update { it.copy(busy = true, message = null, saved = false) }
        viewModelScope.launch {
            repo.postEntry(body)
                .onSuccess { _ui.update { it.copy(busy = false, saved = true, message = "Tersimpan") } }
                .onFailure { e -> _ui.update { it.copy(busy = false, message = e.message) } }
        }
    }
}
