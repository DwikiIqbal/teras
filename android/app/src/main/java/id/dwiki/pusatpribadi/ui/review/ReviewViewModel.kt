package id.dwiki.pusatpribadi.ui.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.dwiki.pusatpribadi.data.DuitRepository
import id.dwiki.pusatpribadi.data.remote.ReviewActionIn
import id.dwiki.pusatpribadi.data.remote.ReviewItemDto
import id.dwiki.pusatpribadi.ui.entry.AMOUNT_UNREADABLE
import id.dwiki.pusatpribadi.ui.entry.parseAmountInput
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ReviewUi(val items: List<ReviewItemDto> = emptyList(), val loading: Boolean = true, val message: String? = null,
    val categories: List<String> = emptyList(),
    val dismissed: List<ReviewItemDto> = emptyList())

/** "Perlu dicek": notifications and receipt emails the parsers could not settle. */
class ReviewViewModel(private val repo: DuitRepository) : ViewModel() {
    private val _ui = MutableStateFlow(ReviewUi())
    val ui: StateFlow<ReviewUi> = _ui.asStateFlow()
    private var loading: Job? = null

    fun refresh() {
        loading?.cancel()
        loading = viewModelScope.launch {
            repo.review().collect { l -> _ui.update { it.copy(items = l.data.orEmpty(), loading = l.loading, message = l.error) } }
        }
    }

    /** Spending categories from the server; the screen falls back to CATEGORY_NAMES while this is empty. */
    fun loadCategories() {
        viewModelScope.launch {
            repo.categories("spending").onSuccess { list ->
                if (list.isNotEmpty()) _ui.update { it.copy(categories = list.map { c -> c.name }) }
            }
        }
    }

    /** Gemini-ignored notifications of the last 7 days; a failed load just keeps the old list. */
    fun loadDismissed() {
        viewModelScope.launch { fetchDismissed() }
    }

    private suspend fun fetchDismissed() {
        repo.dismissedReview().onSuccess { list -> _ui.update { it.copy(dismissed = list) } }
    }

    /** Puts a Gemini-ignored item back; both lists reload afterwards. */
    fun restore(id: Long) {
        viewModelScope.launch {
            repo.restoreReview(id)
                .onSuccess {
                    fetchDismissed()
                    refresh()
                }
                .onFailure { e -> _ui.update { it.copy(message = e.message) } }
        }
    }

    fun ignore(id: Long, source: String = "notification") = resolve(id, source, ReviewActionIn(action = "ignore"))

    fun makeTransaction(id: Long, direction: String, amount: String, name: String, category: String?,
                        source: String = "notification") {
        val v = parseAmountInput(amount) ?: return _ui.update { it.copy(message = AMOUNT_UNREADABLE) }
        resolve(id, source, ReviewActionIn("transaction", direction, v, name.trim().ifEmpty { null }, category))
    }

    private val sending = mutableSetOf<Pair<Long, String>>()

    private fun resolve(id: Long, source: String, body: ReviewActionIn) {
        if (!sending.add(id to source)) return  // a second tap while the first is on its way
        _ui.update { it.copy(message = null) }
        viewModelScope.launch {
            repo.resolveReview(id, body, source)
                .onSuccess {
                    _ui.update { it.copy(items = it.items.filterNot { i -> i.id == id && i.source == source }) }
                    refresh()  // the same payment shown by a second app is closed with it on the server
                }
                .onFailure { e -> _ui.update { it.copy(message = e.message) } }
            sending.remove(id to source)
        }
    }
}
