package id.dwiki.pusatpribadi.ui.goals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.dwiki.pusatpribadi.data.DuitRepository
import id.dwiki.pusatpribadi.data.remote.GoalDto
import id.dwiki.pusatpribadi.data.remote.GoalIn
import id.dwiki.pusatpribadi.data.remote.GoalPatchIn
import id.dwiki.pusatpribadi.ui.entry.parseAmountInput
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class GoalEditorUi(val busy: Boolean = false, val message: String? = null, val saved: Boolean = false,
    val categories: List<String> = emptyList())

/** Create (existing == null) or edit a goal. A limit goal needs a category; a saving goal may have a deadline. */
class GoalEditorViewModel(private val repo: DuitRepository, private val existing: GoalDto?) : ViewModel() {
    private val _ui = MutableStateFlow(GoalEditorUi())
    val ui: StateFlow<GoalEditorUi> = _ui.asStateFlow()

    fun loadCategories() {
        viewModelScope.launch {
            repo.categories("spending").onSuccess { list ->
                if (list.isNotEmpty()) _ui.update { it.copy(categories = list.map { c -> c.name }) }
            }
        }
    }

    fun save(type: String, name: String, target: String, category: String?, deadline: String?) {
        val n = name.trim()
        val t = parseAmountInput(target)
        val msg = when {
            n.isEmpty() -> "Nama wajib diisi"
            t == null -> "Target tidak terbaca"
            type == "limit" && category == null -> "Pilih kategori untuk batas belanja"
            else -> null
        }
        if (msg != null) return _ui.update { it.copy(message = msg) }
        val cat = category.takeIf { type == "limit" }
        val due = deadline?.trim()?.ifEmpty { null }.takeIf { type == "saving" }
        run {
            if (existing == null) repo.createGoal(GoalIn(type, n, t!!, cat, due))
            else repo.patchGoal(existing.id, GoalPatchIn(name = n, targetIdr = t, category = cat, deadline = due))
        }
    }

    fun archive() {
        val g = existing ?: return
        run { repo.patchGoal(g.id, GoalPatchIn(archived = true)) }
    }

    private fun run(call: suspend () -> Result<GoalDto>) {
        _ui.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            call().onSuccess { _ui.update { it.copy(busy = false, saved = true) } }
                .onFailure { e -> _ui.update { it.copy(busy = false, message = e.message) } }
        }
    }
}
