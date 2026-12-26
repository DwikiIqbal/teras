package id.dwiki.pusatpribadi.ui.hermes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.dwiki.pusatpribadi.data.HermesRepository
import id.dwiki.pusatpribadi.data.remote.AttachmentDto
import id.dwiki.pusatpribadi.data.remote.HermesMessageDto
import id.dwiki.pusatpribadi.data.remote.HermesSessionDto
import id.dwiki.pusatpribadi.data.remote.ScanDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HermesUi(
    val sessions: List<HermesSessionDto> = emptyList(),
    val activeSessionId: Long? = null,
    val loadingSessions: Boolean = false,
    val messages: List<HermesMessageDto> = emptyList(),
    val sending: Boolean = false,
    val reachable: Boolean = true,
    val message: String? = null,
    val pendingAttachment: AttachmentDto? = null,
    val pendingScan: ScanDto? = null,
    val uploadingAttachment: Boolean = false,
    val arsipDocs: List<ScanDto> = emptyList(),
)

class HermesViewModel(
    private val repo: HermesRepository,
    private val pollIntervalMs: Long = 2_000L,
    private val maxPollMs: Long = 200_000L,
) : ViewModel() {

    private val _ui = MutableStateFlow(HermesUi())
    val ui: StateFlow<HermesUi> = _ui.asStateFlow()

    private var pollJob: Job? = null

    fun refresh() {
        viewModelScope.launch {
            val previousSessionId = _ui.value.activeSessionId
            var targetSessionId = previousSessionId
            _ui.update { it.copy(loadingSessions = true) }

            try {
                val loadedSessions = repo.sessions()
                targetSessionId = loadedSessions
                    .firstOrNull { it.id == previousSessionId }?.id
                    ?: loadedSessions.firstOrNull()?.id
                _ui.update {
                    it.copy(
                        sessions = loadedSessions,
                        activeSessionId = targetSessionId,
                        loadingSessions = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _ui.update { it.copy(loadingSessions = false) }
            }

            var loadError: String? = null
            try {
                val msgs = repo.messages(sessionId = targetSessionId, afterId = 0)
                _ui.update { cur ->
                    if (cur.activeSessionId != targetSessionId) return@update cur
                    val nextMsgs = if (previousSessionId != targetSessionId) {
                        msgs
                    } else {
                        mergeMessages(cur.messages, msgs)
                    }
                    cur.copy(messages = nextMsgs, message = null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loadError = e.message ?: "Gagal memuat percakapan"
            }

            val reachable = try {
                repo.status().reachable
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }

            _ui.update { cur ->
                cur.copy(reachable = reachable, message = loadError ?: cur.message)
            }

            if (_ui.value.messages.any { it.status == "pending" }) {
                startPolling()
            }
        }
    }

    fun selectSession(sessionId: Long) {
        pollJob?.cancel()
        _ui.update {
            it.copy(
                activeSessionId = sessionId,
                messages = emptyList(),
                message = null,
            )
        }
        viewModelScope.launch {
            try {
                val msgs = repo.messages(sessionId = sessionId, afterId = 0)
                _ui.update { cur ->
                    if (cur.activeSessionId != sessionId) return@update cur
                    cur.copy(messages = msgs, message = null)
                }
                if (_ui.value.activeSessionId == sessionId && _ui.value.messages.any { it.status == "pending" }) {
                    startPolling()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { cur ->
                    if (cur.activeSessionId != sessionId) return@update cur
                    cur.copy(message = e.message ?: "Gagal memuat sesi")
                }
            }
        }
    }

    fun createSession(title: String? = null) {
        pollJob?.cancel()
        viewModelScope.launch {
            try {
                val created = repo.createSession(title?.trim()?.ifEmpty { null })
                _ui.update { cur ->
                    val updatedList = listOf(created) + cur.sessions.filterNot { it.id == created.id }
                    cur.copy(
                        sessions = updatedList,
                        activeSessionId = created.id,
                        messages = emptyList(),
                        message = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(message = e.message ?: "Gagal membuat sesi baru") }
            }
        }
    }

    fun renameSession(sessionId: Long, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            try {
                val updated = repo.renameSession(sessionId, clean)
                _ui.update { cur ->
                    cur.copy(
                        sessions = cur.sessions.map { if (it.id == sessionId) updated else it },
                        message = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(message = e.message ?: "Gagal mengubah nama sesi") }
            }
        }
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch {
            try {
                repo.deleteSession(sessionId)
                val wasActive = _ui.value.activeSessionId == sessionId
                val remaining = _ui.value.sessions.filterNot { it.id == sessionId }
                if (!wasActive) {
                    _ui.update { it.copy(sessions = remaining, message = null) }
                    return@launch
                }

                pollJob?.cancel()
                val nextId = remaining.firstOrNull()?.id
                _ui.update {
                    it.copy(
                        sessions = remaining,
                        activeSessionId = nextId,
                        messages = emptyList(),
                        message = null,
                    )
                }
                if (nextId != null) {
                    val msgs = repo.messages(sessionId = nextId, afterId = 0)
                    _ui.update { cur ->
                        if (cur.activeSessionId != nextId) return@update cur
                        cur.copy(messages = msgs, message = null)
                    }
                    if (_ui.value.activeSessionId == nextId && _ui.value.messages.any { it.status == "pending" }) {
                        startPolling()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(message = e.message ?: "Gagal menghapus sesi") }
            }
        }
    }

    fun uploadAttachment(filename: String, mimeType: String, bytes: ByteArray) {
        viewModelScope.launch {
            _ui.update { it.copy(uploadingAttachment = true, message = null) }
            try {
                val att = repo.uploadAttachment(filename, mimeType, bytes)
                _ui.update {
                    it.copy(
                        uploadingAttachment = false,
                        pendingAttachment = att,
                        pendingScan = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update {
                    it.copy(
                        uploadingAttachment = false,
                        message = e.message ?: "Gagal mengunggah lampiran",
                    )
                }
            }
        }
    }

    fun selectScan(doc: ScanDto) {
        _ui.update { it.copy(pendingScan = doc, pendingAttachment = null, message = null) }
    }

    fun clearPendingAttachment() {
        _ui.update { it.copy(pendingAttachment = null, pendingScan = null) }
    }

    fun showError(err: String) {
        _ui.update { it.copy(message = err) }
    }

    fun loadArsipDocs() {
        viewModelScope.launch {
            try {
                val docs = repo.scans()
                _ui.update { it.copy(arsipDocs = docs, message = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(message = e.message ?: "Gagal memuat Arsip") }
            }
        }
    }

    fun send(rawText: String) {
        val cur = _ui.value
        val attId = cur.pendingAttachment?.id
        val scanId = cur.pendingScan?.id
        val sessionId = cur.activeSessionId
        val text = rawText.trim().ifEmpty {
            if (attId != null || scanId != null) "Tolong baca dan ringkas dokumen ini." else return
        }

        viewModelScope.launch {
            _ui.update { it.copy(sending = true, message = null) }
            try {
                val created = repo.send(text, attachmentId = attId, scanId = scanId, sessionId = sessionId)
                val resolvedSessionId = sessionId ?: created.firstOrNull()?.sessionId
                _ui.update { state ->
                    if (sessionId != null && state.activeSessionId != sessionId) {
                        return@update state.copy(sending = false)
                    }
                    state.copy(
                        activeSessionId = state.activeSessionId ?: resolvedSessionId,
                        messages = mergeMessages(state.messages, created),
                        sending = false,
                        reachable = true,
                        pendingAttachment = null,
                        pendingScan = null,
                    )
                }
                try {
                    val updatedSessions = repo.sessions()
                    _ui.update { state ->
                        state.copy(
                            sessions = updatedSessions,
                            activeSessionId = state.activeSessionId ?: updatedSessions.firstOrNull()?.id,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Best-effort refresh for auto-title / preview updates.
                }
                if (created.any { it.status == "pending" }) {
                    startPolling()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(sending = false, message = e.message ?: "Gagal mengirim pesan") }
            }
        }
    }

    fun retry(errorMessageId: Long) {
        val msgs = _ui.value.messages
        val idx = msgs.indexOfFirst { it.id == errorMessageId }
        val prevUser = if (idx > 0) {
            msgs.subList(0, idx).lastOrNull { it.role == "user" }
        } else {
            msgs.lastOrNull { it.role == "user" }
        } ?: return
        send(prevUser.content)
    }

    fun approve(confirmationId: Long) = decide(confirmationId, approve = true)

    fun reject(confirmationId: Long) = decide(confirmationId, approve = false)

    private fun decide(confirmationId: Long, approve: Boolean) {
        val sessionId = _ui.value.activeSessionId
        viewModelScope.launch {
            try {
                val decision = if (approve) repo.approve(confirmationId) else repo.reject(confirmationId)
                _ui.update { cur ->
                    val updated = cur.messages.map { m ->
                        val conf = m.confirmation
                        if (conf != null && conf.id == confirmationId) {
                            m.copy(confirmation = conf.copy(status = decision.status))
                        } else {
                            m
                        }
                    }
                    cur.copy(messages = updated, message = null)
                }
                val msgs = repo.messages(sessionId = sessionId, afterId = 0)
                _ui.update { cur ->
                    if (cur.activeSessionId != sessionId) return@update cur
                    cur.copy(messages = mergeMessages(cur.messages, msgs))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(message = e.message ?: "Gagal memproses konfirmasi") }
            }
        }
    }

    private fun startPolling() {
        pollJob?.cancel()
        val sessionId = _ui.value.activeSessionId
        pollJob = viewModelScope.launch {
            var elapsed = 0L
            while (elapsed < maxPollMs) {
                if (_ui.value.activeSessionId != sessionId) break
                val firstPendingId = _ui.value.messages.firstOrNull { it.status == "pending" }?.id ?: break
                delay(pollIntervalMs)
                elapsed += pollIntervalMs
                val afterId = (firstPendingId - 1L).coerceAtLeast(0L)
                try {
                    val fresh = repo.messages(sessionId = sessionId, afterId = afterId)
                    if (_ui.value.activeSessionId != sessionId) break
                    _ui.update { it.copy(messages = mergeMessages(it.messages, fresh), reachable = true) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Keep polling until maxPollMs or server marks pending stale.
                }
                if (_ui.value.messages.none { it.status == "pending" }) break
            }
        }
    }

    private fun mergeMessages(
        existing: List<HermesMessageDto>,
        incoming: List<HermesMessageDto>,
    ): List<HermesMessageDto> {
        if (incoming.isEmpty()) return existing
        val map = LinkedHashMap<Long, HermesMessageDto>(existing.size + incoming.size)
        for (m in existing) map[m.id] = m
        for (m in incoming) map[m.id] = m
        return map.values.sortedBy { it.id }
    }
}
