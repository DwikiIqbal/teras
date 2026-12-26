package id.dwiki.pusatpribadi.ui.agent

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.dwiki.pusatpribadi.data.remote.AgentApprovalDto
import id.dwiki.pusatpribadi.data.remote.AgentApprovalResolveIn
import id.dwiki.pusatpribadi.data.remote.AgentCronCreateIn
import id.dwiki.pusatpribadi.data.remote.AgentCronDto
import id.dwiki.pusatpribadi.data.remote.AgentCronPatchIn
import id.dwiki.pusatpribadi.data.remote.AgentFilePreviewDto
import id.dwiki.pusatpribadi.data.remote.AgentMessageIn
import id.dwiki.pusatpribadi.data.remote.AgentModelDto
import id.dwiki.pusatpribadi.data.remote.AgentSessionCreateIn
import id.dwiki.pusatpribadi.data.remote.AgentSessionDto
import id.dwiki.pusatpribadi.data.remote.AgentSessionPatchIn
import id.dwiki.pusatpribadi.data.remote.AgentStatusDto
import id.dwiki.pusatpribadi.data.remote.AgentStreamClient
import id.dwiki.pusatpribadi.data.remote.AgentStreamEvent
import id.dwiki.pusatpribadi.data.remote.AgentSummaryItemsDto
import id.dwiki.pusatpribadi.data.remote.LaptopInterveneIn
import id.dwiki.pusatpribadi.data.remote.LaptopStatusDto
import id.dwiki.pusatpribadi.data.remote.PusatApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

data class UiToolCall(val name: String, val args: String, val output: String = "")

data class UiMessage(
    val id: String,
    val role: String,
    val content: String,
    val thoughts: List<String> = emptyList(),
    val toolCalls: List<UiToolCall> = emptyList(),
    val streaming: Boolean = false,
)

data class AgentUiState(
    val sessions: List<AgentSessionDto> = emptyList(),
    val cronSessions: List<AgentSessionDto> = emptyList(),
    val crons: List<AgentCronDto> = emptyList(),
    val activeSessionId: String? = null,
    val messages: List<UiMessage> = emptyList(),
    val pendingApprovals: List<AgentApprovalDto> = emptyList(),
    val summaryItems: AgentSummaryItemsDto = AgentSummaryItemsDto(),
    val filePreview: AgentFilePreviewDto? = null,
    val status: AgentStatusDto = AgentStatusDto(),
    val models: List<AgentModelDto> = emptyList(),
    val laptop: LaptopStatusDto = LaptopStatusDto(),
    val laptopError: String? = null,
    val draftText: String = "",
    val searchQuery: String = "",
    val isRunning: Boolean = false,
    val bannerMessage: String? = null,
    val error: String? = null,
) {
    val activeSession: AgentSessionDto?
        get() = sessions.firstOrNull { it.id == activeSessionId }
            ?: cronSessions.firstOrNull { it.id == activeSessionId }

    val activeSessionApprovals: List<AgentApprovalDto>
        get() = pendingApprovals.filter { it.sessionId == activeSessionId }

    val pendingApprovalCount: Int
        get() = maxOf(pendingApprovals.size, status.pendingApprovals)

    fun modelDisplayName(modelId: String?): String {
        val id = modelId ?: "gemini-4-neon-high"
        return models.firstOrNull { it.id == id }?.name ?: id
    }
}

class AgentViewModel(
    private val apiProvider: suspend () -> PusatApi?,
    private val credentialsProvider: suspend () -> Pair<String, String>?,
    private val streamClient: AgentStreamClient,
) : ViewModel() {
    private val _state = MutableStateFlow(AgentUiState())
    val state: StateFlow<AgentUiState> = _state.asStateFlow()

    private var streamJob: Job? = null

    fun updateDraft(text: String) {
        _state.update { it.copy(draftText = text) }
    }

    fun updateSearch(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun prefillSharedText(text: String) {
        if (text.isNotBlank()) {
            _state.update { it.copy(draftText = text) }
        }
    }

    fun openDeepLinkSession(sessionId: String) {
        _state.update { it.copy(activeSessionId = sessionId) }
        selectSession(sessionId)
    }

    fun dismissFilePreview() {
        _state.update { it.copy(filePreview = null) }
    }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }

    fun dismissBanner() {
        _state.update { it.copy(bannerMessage = null) }
    }

    fun refreshAll() {
        viewModelScope.launch {
            val api = apiProvider() ?: run {
                _state.update { it.copy(error = "Server belum dikonfigurasi di Pengaturan.") }
                return@launch
            }
            runCatching {
                val sessions = api.listAgentSessions("chat")
                val cronSessions = api.listAgentSessions("cron")
                val crons = api.listAgentCrons()
                val approvals = api.listAgentApprovals("pending")
                val status = api.agentStatus()
                val models = runCatching { api.listAgentModels() }.getOrDefault(emptyList())
                val laptopResult = runCatching { api.laptopStatus() }
                val activeId = _state.value.activeSessionId ?: sessions.firstOrNull()?.id
                _state.update {
                    it.copy(
                        sessions = sessions,
                        cronSessions = cronSessions,
                        crons = crons,
                        pendingApprovals = approvals,
                        status = status,
                        models = models.ifEmpty { it.models },
                        laptop = laptopResult.getOrDefault(it.laptop),
                        laptopError = laptopResult.exceptionOrNull()?.let { err ->
                            err.message ?: "Gagal konek ke server (cek Tailscale di HP)"
                        },
                        activeSessionId = activeId,
                        error = null,
                    )
                }
                if (activeId != null) loadSessionDetails(api, activeId)
            }.onFailure { e ->
                _state.update { it.copy(error = e.message ?: "Gagal memuat Agent") }
            }
        }
    }

    fun newSession(model: String = "gemini-4-neon-high", mode: String = "hybrid") {
        viewModelScope.launch {
            val api = apiProvider() ?: return@launch
            runCatching {
                val created = api.createAgentSession(AgentSessionCreateIn(model = model, mode = mode))
                _state.update {
                    it.copy(
                        sessions = listOf(created) + it.sessions,
                        activeSessionId = created.id,
                        messages = emptyList(),
                        summaryItems = AgentSummaryItemsDto(),
                        error = null,
                    )
                }
            }.onFailure { e -> _state.update { it.copy(error = e.message) } }
        }
    }

    fun selectSession(sessionId: String) {
        streamJob?.cancel()
        _state.update { it.copy(activeSessionId = sessionId, filePreview = null, bannerMessage = null) }
        viewModelScope.launch {
            val api = apiProvider() ?: return@launch
            runCatching { loadSessionDetails(api, sessionId) }
                .onFailure { e -> _state.update { it.copy(error = e.message) } }
        }
    }

    private suspend fun loadSessionDetails(api: PusatApi, sessionId: String) {
        val msgs = api.listAgentMessages(sessionId).map { dto ->
            val tools = mutableListOf<UiToolCall>()
            dto.toolCalls.forEach { obj ->
                val type = obj["type"]?.jsonPrimitive?.contentOrNull ?: "tool_call"
                val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@forEach
                if (type == "tool_result") {
                    val out = obj["output"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val idx = tools.indexOfLast { it.name == name && it.output.isEmpty() }
                    if (idx >= 0) tools[idx] = tools[idx].copy(output = out)
                } else {
                    tools.add(
                        UiToolCall(
                            name = name,
                            args = obj["args"]?.toString().orEmpty(),
                            output = obj["output"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        )
                    )
                }
            }
            UiMessage(dto.id, dto.role, dto.content, dto.thoughts, tools)
        }
        val summary = runCatching { api.getAgentSummaryItems(sessionId) }.getOrDefault(AgentSummaryItemsDto())
        val approvals = runCatching { api.listAgentApprovals("pending") }.getOrDefault(emptyList())
        val activeMeta = _state.value.sessions.firstOrNull { it.id == sessionId }
            ?: _state.value.cronSessions.firstOrNull { it.id == sessionId }
        val activeRunning = activeMeta?.status == "running" || activeMeta?.status == "waiting_approval"

        val finalMessages = if (activeRunning && msgs.lastOrNull()?.role != "assistant") {
            msgs + UiMessage("live-$sessionId", "assistant", "", streaming = true)
        } else if (activeRunning && msgs.isNotEmpty()) {
            msgs.dropLast(1) + msgs.last().copy(streaming = true)
        } else {
            msgs
        }
        _state.update {
            it.copy(
                messages = finalMessages,
                summaryItems = summary,
                pendingApprovals = approvals,
                isRunning = activeRunning,
            )
        }
        if (activeRunning && streamJob?.isActive != true) {
            val creds = credentialsProvider()
            val liveBotId = finalMessages.lastOrNull { it.role == "assistant" }?.id
            if (creds != null && liveBotId != null) {
                startStreaming(creds.first, creds.second, sessionId, liveBotId)
            }
        }
    }

    fun sendMessage(rawText: String = _state.value.draftText) {
        val text = rawText.trim()
        if (text.isEmpty()) return
        viewModelScope.launch {
            val api = apiProvider() ?: return@launch
            val creds = credentialsProvider() ?: return@launch
            val sessionId = _state.value.activeSessionId ?: run {
                val created = api.createAgentSession(AgentSessionCreateIn())
                _state.update { it.copy(sessions = listOf(created) + it.sessions, activeSessionId = created.id) }
                created.id
            }

            val userMsg = UiMessage("u-${System.currentTimeMillis()}", "user", text)
            val botMsg = UiMessage("a-${System.currentTimeMillis()}", "assistant", "", streaming = true)
            _state.update {
                it.copy(
                    draftText = "",
                    isRunning = true,
                    bannerMessage = null,
                    error = null,
                    messages = it.messages + userMsg + botMsg,
                )
            }

            startStreaming(creds.first, creds.second, sessionId, botMsg.id)
            runCatching { api.sendAgentMessage(sessionId, AgentMessageIn(text)) }
                .onFailure { e ->
                    streamJob?.cancel()
                    updateBot(botMsg.id) { it.copy(streaming = false) }
                    _state.update { it.copy(isRunning = false, error = e.message) }
                }
        }
    }

    private fun startStreaming(baseUrl: String, token: String, sessionId: String, botMsgId: String) {
        streamJob?.cancel()
        streamJob = viewModelScope.launch {
            streamClient.streamSession(baseUrl, token, sessionId)
                .catch { e -> _state.update { it.copy(isRunning = false, error = e.message) } }
                .collect { ev ->
                    when (ev) {
                        is AgentStreamEvent.Thought -> updateBot(botMsgId) { m ->
                            m.copy(thoughts = m.thoughts + ev.text)
                        }
                        is AgentStreamEvent.Token -> updateBot(botMsgId) { m ->
                            m.copy(content = m.content + ev.text)
                        }
                        is AgentStreamEvent.ToolCall -> updateBot(botMsgId) { m ->
                            m.copy(toolCalls = m.toolCalls + UiToolCall(ev.name, ev.args))
                        }
                        is AgentStreamEvent.ToolResult -> updateBot(botMsgId) { m ->
                            val updated = m.toolCalls.toMutableList()
                            val idx = updated.indexOfLast { it.name == ev.name && it.output.isEmpty() }
                            if (idx >= 0) updated[idx] = updated[idx].copy(output = ev.output)
                            m.copy(toolCalls = updated)
                        }
                        is AgentStreamEvent.ApprovalRequired -> _state.update { st ->
                            val dto = AgentApprovalDto(
                                id = ev.approvalId,
                                sessionId = ev.sessionId,
                                toolName = ev.toolName,
                                summary = ev.summary,
                                riskLevel = ev.riskLevel,
                                status = "pending",
                            )
                            val list = st.pendingApprovals.filterNot { it.id == dto.id } + dto
                            st.copy(pendingApprovals = list)
                        }
                        is AgentStreamEvent.Status -> _state.update { st ->
                            st.copy(
                                isRunning = ev.status == "running" || ev.status == "waiting_approval",
                                bannerMessage = ev.message ?: st.bannerMessage,
                            )
                        }
                        is AgentStreamEvent.Error -> {
                            updateBot(botMsgId) { it.copy(streaming = false) }
                            _state.update { it.copy(isRunning = false, error = ev.message) }
                        }
                        is AgentStreamEvent.Done -> {
                            updateBot(botMsgId) { it.copy(streaming = false) }
                            _state.update { it.copy(isRunning = false) }
                            refreshSummaryAndSessions(sessionId)
                        }
                    }
                }
        }
    }

    private fun updateBot(botMsgId: String, transform: (UiMessage) -> UiMessage) {
        _state.update { st ->
            st.copy(messages = st.messages.map { if (it.id == botMsgId) transform(it) else it })
        }
    }

    private fun refreshSummaryAndSessions(sessionId: String) {
        viewModelScope.launch {
            val api = apiProvider() ?: return@launch
            runCatching {
                val summary = api.getAgentSummaryItems(sessionId)
                val sessions = api.listAgentSessions("chat")
                val cronSessions = api.listAgentSessions("cron")
                val approvals = api.listAgentApprovals("pending")
                val status = api.agentStatus()
                _state.update {
                    it.copy(
                        summaryItems = summary,
                        sessions = sessions,
                        cronSessions = cronSessions,
                        pendingApprovals = approvals,
                        status = status,
                    )
                }
            }
        }
    }

    fun cancelActiveTurn() {
        val sid = _state.value.activeSessionId ?: return
        streamJob?.cancel()
        viewModelScope.launch {
            val api = apiProvider() ?: return@launch
            runCatching { api.cancelAgentSession(sid) }
            _state.update { it.copy(isRunning = false) }
        }
    }

    fun resolveApproval(approvalId: String, action: String) {
        viewModelScope.launch {
            val api = apiProvider() ?: return@launch
            runCatching {
                api.resolveAgentApproval(approvalId, AgentApprovalResolveIn(action))
                _state.update { st ->
                    val remaining = st.pendingApprovals.filterNot { it.id == approvalId }
                    st.copy(
                        pendingApprovals = remaining,
                        status = st.status.copy(pendingApprovals = remaining.size),
                    )
                }
            }.onFailure { e -> _state.update { it.copy(error = e.message) } }
        }
    }

    fun toggleSessionMode() {
        val current = _state.value.activeSession ?: return
        val nextMode = if (current.mode == "hybrid") "auto" else "hybrid"
        viewModelScope.launch {
            val api = apiProvider() ?: return@launch
            runCatching {
                val updated = api.patchAgentSession(current.id, AgentSessionPatchIn(mode = nextMode))
                _state.update { st ->
                    st.copy(
                        sessions = st.sessions.map { if (it.id == updated.id) updated else it },
                        cronSessions = st.cronSessions.map { if (it.id == updated.id) updated else it },
                    )
                }
            }
        }
    }

    fun setSessionModel(model: String) {
        val current = _state.value.activeSession ?: return
        viewModelScope.launch {
            val api = apiProvider() ?: return@launch
            runCatching {
                val updated = api.patchAgentSession(current.id, AgentSessionPatchIn(model = model))
                _state.update { st ->
                    st.copy(
                        sessions = st.sessions.map { if (it.id == updated.id) updated else it },
                        cronSessions = st.cronSessions.map { if (it.id == updated.id) updated else it },
                    )
                }
            }
        }
    }

    fun renameSession(sessionId: String, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val api = apiProvider() ?: return@launch
            runCatching {
                val updated = api.patchAgentSession(sessionId, AgentSessionPatchIn(title = clean))
                _state.update { st ->
                    st.copy(
                        sessions = st.sessions.map { if (it.id == updated.id) updated else it },
                        cronSessions = st.cronSessions.map { if (it.id == updated.id) updated else it },
                    )
                }
            }.onFailure { e -> _state.update { it.copy(error = e.message) } }
        }
    }

    fun togglePinSession(session: AgentSessionDto) {
        viewModelScope.launch {
            val api = apiProvider() ?: return@launch
            runCatching {
                val updated = api.patchAgentSession(session.id, AgentSessionPatchIn(pinned = !session.pinned))
                _state.update { st ->
                    st.copy(
                        sessions = st.sessions.map { if (it.id == updated.id) updated else it },
                        cronSessions = st.cronSessions.map { if (it.id == updated.id) updated else it },
                    )
                }
            }.onFailure { e -> _state.update { it.copy(error = e.message) } }
        }
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            val api = apiProvider() ?: return@launch
            runCatching {
                if (_state.value.activeSessionId == sessionId) {
                    streamJob?.cancel()
                }
                api.deleteAgentSession(sessionId)
                val remaining = _state.value.sessions.filterNot { it.id == sessionId }
                val remainingCron = _state.value.cronSessions.filterNot { it.id == sessionId }
                val nextActive = if (_state.value.activeSessionId == sessionId) {
                    remaining.firstOrNull()?.id
                } else {
                    _state.value.activeSessionId
                }
                _state.update { st ->
                    st.copy(
                        sessions = remaining,
                        cronSessions = remainingCron,
                        activeSessionId = nextActive,
                        messages = if (st.activeSessionId == sessionId) emptyList() else st.messages,
                        isRunning = if (st.activeSessionId == sessionId) false else st.isRunning,
                    )
                }
                if (nextActive != null && nextActive != sessionId) {
                    runCatching { loadSessionDetails(api, nextActive) }
                }
            }.onFailure { e -> _state.update { it.copy(error = e.message) } }
        }
    }

    fun deleteCron(cronId: String) {
        viewModelScope.launch {
            val api = apiProvider() ?: return@launch
            runCatching {
                api.deleteAgentCron(cronId)
                _state.update { st -> st.copy(crons = st.crons.filterNot { it.id == cronId }) }
            }.onFailure { e -> _state.update { it.copy(error = e.message) } }
        }
    }

    fun previewFile(path: String) {
        val sid = _state.value.activeSessionId ?: return
        viewModelScope.launch {
            val api = apiProvider() ?: return@launch
            runCatching {
                val preview = api.getAgentFilePreview(sid, path)
                _state.update { it.copy(filePreview = preview) }
            }.onFailure { e -> _state.update { it.copy(error = e.message) } }
        }
    }

    fun createCron(name: String, cronExpr: String, prompt: String, policy: String) {
        viewModelScope.launch {
            val api = apiProvider() ?: return@launch
            runCatching {
                val created = api.createAgentCron(
                    AgentCronCreateIn(name = name, cronExpr = cronExpr, prompt = prompt, approvalPolicy = policy)
                )
                _state.update { it.copy(crons = it.crons + created) }
            }.onFailure { e -> _state.update { it.copy(error = e.message) } }
        }
    }

    fun toggleCron(cron: AgentCronDto) {
        viewModelScope.launch {
            val api = apiProvider() ?: return@launch
            runCatching {
                val updated = api.patchAgentCron(cron.id, AgentCronPatchIn(enabled = !cron.enabled))
                _state.update { st -> st.copy(crons = st.crons.map { if (it.id == updated.id) updated else it }) }
            }
        }
    }

    fun runCronNow(cronId: String) {
        viewModelScope.launch {
            val api = apiProvider() ?: return@launch
            runCatching {
                api.runAgentCronNow(cronId)
                _state.update { it.copy(bannerMessage = "Cron dijalankan di background") }
            }
        }
    }

    fun refreshLaptop() {
        viewModelScope.launch {
            val api = apiProvider() ?: run {
                _state.update { it.copy(laptopError = "Server belum dikonfigurasi di Pengaturan.") }
                return@launch
            }
            runCatching { api.laptopStatus() }
                .onSuccess { lap ->
                    _state.update { it.copy(laptop = lap, laptopError = null) }
                }
                .onFailure { e ->
                    _state.update {
                        it.copy(laptopError = e.message ?: "Gagal konek ke server (cek Tailscale di HP)")
                    }
                }
        }
    }

    fun interveneLaptop(action: String, conversationId: String? = null, prompt: String? = null) {
        viewModelScope.launch {
            val api = apiProvider() ?: return@launch
            runCatching {
                api.laptopIntervene(LaptopInterveneIn(action, conversationId, prompt))
                _state.update { it.copy(bannerMessage = "Perintah $action dikirim ke laptop") }
                refreshLaptop()
            }.onFailure { e -> _state.update { it.copy(error = e.message) } }
        }
    }
}

