package id.dwiki.pusatpribadi.ui.keep

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.dwiki.pusatpribadi.data.remote.ChecklistItemDto
import id.dwiki.pusatpribadi.data.remote.KeepNoteCreateIn
import id.dwiki.pusatpribadi.data.remote.KeepNoteDto
import id.dwiki.pusatpribadi.data.remote.KeepNotePatchIn
import id.dwiki.pusatpribadi.data.remote.KeepStatusDto
import id.dwiki.pusatpribadi.data.remote.PusatApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class KeepUi(
    val notes: List<KeepNoteDto> = emptyList(),
    val status: KeepStatusDto? = null,
    val knownLabels: Set<String> = emptySet(),
    val showArchived: Boolean = false,
    val selectedLabel: String = "",
    val query: String = "",
    val loading: Boolean = false,
    val syncing: Boolean = false,
    val message: String? = null,
) {
    val syncDisconnected: Boolean get() = status?.lastError != null
    val unconfigured: Boolean get() = status != null && !status.configured
    val availableLabels: List<String>
        get() = buildSet {
            addAll(knownLabels)
            notes.forEach { addAll(it.labels) }
            if (selectedLabel.isNotBlank()) add(selectedLabel)
        }.sorted()
    val pinnedNotes: List<KeepNoteDto> get() = notes.filter { it.pinned }
    val otherNotes: List<KeepNoteDto> get() = notes.filter { !it.pinned }
}

class KeepViewModel(
    private val api: suspend () -> PusatApi?,
    private val searchDebounceMs: Long = 250L,
) : ViewModel() {
    private val _ui = MutableStateFlow(KeepUi())
    val ui: StateFlow<KeepUi> = _ui.asStateFlow()

    private var loadJob: Job? = null

    fun refresh(includeStatus: Boolean = true) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            loadInternal(includeStatus = includeStatus)
        }
    }

    private suspend fun loadInternal(includeStatus: Boolean) {
        val client = api() ?: run {
            _ui.update { it.copy(loading = false, message = "Server belum diatur") }
            return
        }
        val state = _ui.value
        _ui.update { it.copy(loading = true) }
        try {
            val notes = client.keepNotes(
                archived = state.showArchived,
                label = state.selectedLabel,
                q = state.query,
            )
            _ui.update { cur ->
                cur.copy(
                    notes = notes,
                    knownLabels = cur.knownLabels + notes.flatMap { it.labels },
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _ui.update { it.copy(message = "Gagal memuat catatan dari server") }
        }
        if (includeStatus) {
            try {
                val status = client.keepStatus()
                _ui.update { it.copy(status = status) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep existing status & cached notes intact.
            }
        }
        _ui.update { it.copy(loading = false) }
    }

    fun setShowArchived(archived: Boolean) {
        if (_ui.value.showArchived == archived) return
        _ui.update { it.copy(showArchived = archived) }
        refresh(includeStatus = _ui.value.status == null)
    }

    fun setLabelFilter(label: String) {
        val next = if (_ui.value.selectedLabel == label) "" else label
        _ui.update { it.copy(selectedLabel = next) }
        refresh(includeStatus = _ui.value.status == null)
    }

    fun setQuery(query: String) {
        _ui.update { it.copy(query = query) }
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            if (searchDebounceMs > 0L) delay(searchDebounceMs)
            loadInternal(includeStatus = false)
        }
    }

    fun createNote(
        title: String,
        body: String = "",
        listItems: List<ChecklistItemDto>? = null,
        color: String = "DEFAULT",
        pinned: Boolean = false,
        labels: List<String> = emptyList(),
    ) {
        viewModelScope.launch {
            val client = api() ?: run {
                _ui.update { it.copy(message = "Server belum diatur") }
                return@launch
            }
            try {
                val created = client.createKeepNote(
                    KeepNoteCreateIn(
                        title = title,
                        body = body,
                        listItems = listItems,
                        color = color,
                        pinned = pinned,
                        labels = labels,
                    ),
                )
                _ui.update { cur ->
                    val updated = if (!cur.showArchived) {
                        sortNotes(listOf(created) + cur.notes.filterNot { it.id == created.id })
                    } else {
                        cur.notes
                    }
                    cur.copy(
                        notes = updated,
                        knownLabels = cur.knownLabels + created.labels,
                        message = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _ui.update { it.copy(message = "Gagal menyimpan catatan") }
            }
        }
    }

    fun updateNote(id: Long, patch: KeepNotePatchIn) {
        viewModelScope.launch {
            val client = api() ?: run {
                _ui.update { it.copy(message = "Server belum diatur") }
                return@launch
            }
            try {
                val updated = client.patchKeepNote(id, patch.toJson())
                _ui.update { cur ->
                    val nextNotes = if (updated.archived != cur.showArchived) {
                        cur.notes.filterNot { it.id == id }
                    } else {
                        sortNotes(cur.notes.map { if (it.id == id) updated else it })
                    }
                    cur.copy(
                        notes = nextNotes,
                        knownLabels = cur.knownLabels + updated.labels,
                        message = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _ui.update { it.copy(message = "Gagal memperbarui catatan") }
            }
        }
    }

    fun toggleChecklistItem(noteId: Long, itemIndex: Int) {
        val note = _ui.value.notes.firstOrNull { it.id == noteId } ?: return
        val items = note.listItems ?: return
        if (itemIndex !in items.indices) return
        val updatedItems = items.mapIndexed { idx, item ->
            if (idx == itemIndex) item.copy(checked = !item.checked) else item
        }
        updateNote(noteId, KeepNotePatchIn(listItems = updatedItems))
    }

    fun togglePin(note: KeepNoteDto) {
        updateNote(note.id, KeepNotePatchIn(pinned = !note.pinned))
    }

    fun toggleArchive(note: KeepNoteDto) {
        updateNote(note.id, KeepNotePatchIn(archived = !note.archived))
    }

    fun deleteNote(noteId: Long) {
        viewModelScope.launch {
            val client = api() ?: run {
                _ui.update { it.copy(message = "Server belum diatur") }
                return@launch
            }
            try {
                val resp = client.deleteKeepNote(noteId)
                if (resp.isSuccessful) {
                    _ui.update { cur -> cur.copy(notes = cur.notes.filterNot { it.id == noteId }, message = null) }
                } else {
                    _ui.update { it.copy(message = "Gagal menghapus catatan") }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _ui.update { it.copy(message = "Gagal menghapus catatan") }
            }
        }
    }

    fun syncNow() {
        loadJob?.cancel()
        viewModelScope.launch {
            val client = api() ?: run {
                _ui.update { it.copy(message = "Server belum diatur") }
                return@launch
            }
            _ui.update { it.copy(syncing = true, message = null) }
            try {
                val result = client.syncKeep()
                loadInternal(includeStatus = true)
                val msg = if (result.ok) {
                    "Sync selesai (${result.pulled} ditarik, ${result.pushed} dikirim)"
                } else {
                    result.error?.let { "Sync gagal: $it" } ?: "Sync Google Keep gagal"
                }
                _ui.update { it.copy(syncing = false, message = msg) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _ui.update { it.copy(syncing = false, message = "Gagal menghubungi server saat sync") }
            }
        }
    }

    fun clearMessage() {
        _ui.update { it.copy(message = null) }
    }

    private fun sortNotes(notes: List<KeepNoteDto>): List<KeepNoteDto> =
        notes.sortedWith(compareByDescending<KeepNoteDto> { it.pinned }.thenByDescending { it.updatedAt }.thenByDescending { it.id })
}
