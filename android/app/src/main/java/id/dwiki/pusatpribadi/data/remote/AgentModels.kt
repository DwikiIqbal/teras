package id.dwiki.pusatpribadi.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class AgentSessionCreateIn(
    val title: String = "New Chat",
    val model: String = "gemini-4-neon-high",
    val mode: String = "hybrid",
)

@Serializable
data class AgentSessionPatchIn(
    val title: String? = null,
    val model: String? = null,
    val mode: String? = null,
    val pinned: Boolean? = null,
    val archived: Boolean? = null,
)

@Serializable
data class AgentSessionDto(
    val id: String,
    @SerialName("agy_conversation_id") val agyConversationId: String? = null,
    val kind: String = "chat",
    @SerialName("cron_job_id") val cronJobId: String? = null,
    val title: String,
    val status: String = "idle",
    val model: String = "flash",
    val mode: String = "hybrid",
    val pinned: Boolean = false,
    val archived: Boolean = false,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class AgentMessageIn(val content: String)

@Serializable
data class AgentAcceptedOut(
    val accepted: Boolean,
    @SerialName("session_id") val sessionId: String? = null,
)

@Serializable
data class AgentCancelOut(val cancelled: Boolean)

@Serializable
data class AgentMessageDto(
    val id: String,
    @SerialName("session_id") val sessionId: String,
    val role: String,
    val content: String = "",
    val thoughts: List<String> = emptyList(),
    @SerialName("tool_calls") val toolCalls: List<JsonObject> = emptyList(),
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class AgentApprovalDto(
    val id: String,
    @SerialName("session_id") val sessionId: String,
    @SerialName("tool_name") val toolName: String,
    @SerialName("tool_args") val toolArgs: JsonObject = JsonObject(emptyMap()),
    val summary: String = "",
    @SerialName("risk_level") val riskLevel: String = "write",
    val status: String = "pending",
    @SerialName("expires_at") val expiresAt: String = "",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("resolved_at") val resolvedAt: String? = null,
)

@Serializable
data class AgentApprovalResolveIn(val action: String)

@Serializable
data class AgentCronCreateIn(
    val name: String,
    @SerialName("cron_expr") val cronExpr: String,
    val timezone: String = "Asia/Jakarta",
    val prompt: String,
    val model: String = "flash",
    val enabled: Boolean = true,
    @SerialName("approval_policy") val approvalPolicy: String = "safe_only",
)

@Serializable
data class AgentCronPatchIn(
    val name: String? = null,
    @SerialName("cron_expr") val cronExpr: String? = null,
    val prompt: String? = null,
    val model: String? = null,
    val enabled: Boolean? = null,
    @SerialName("approval_policy") val approvalPolicy: String? = null,
)

@Serializable
data class AgentCronDto(
    val id: String,
    val name: String,
    @SerialName("cron_expr") val cronExpr: String,
    val timezone: String = "Asia/Jakarta",
    val prompt: String,
    val model: String = "flash",
    val enabled: Boolean = true,
    @SerialName("approval_policy") val approvalPolicy: String = "safe_only",
    @SerialName("last_run_at") val lastRunAt: String? = null,
    @SerialName("last_status") val lastStatus: String? = null,
    @SerialName("next_run_at") val nextRunAt: String? = null,
)

@Serializable
data class AgentSummaryItemsDto(
    @SerialName("files_changed") val filesChanged: List<String> = emptyList(),
    val artifacts: List<String> = emptyList(),
)

@Serializable
data class AgentFilePreviewDto(
    val path: String,
    val content: String,
    val truncated: Boolean = false,
)

@Serializable
data class AgentStatusDto(
    @SerialName("daemon_configured") val daemonConfigured: Boolean = false,
    @SerialName("auth_state") val authState: String = "ok",
    @SerialName("active_runs") val activeRuns: Int = 0,
    @SerialName("pending_approvals") val pendingApprovals: Int = 0,
    @SerialName("quota_message") val quotaMessage: String? = null,
)

@Serializable
data class AgentModelDto(
    val id: String,
    val name: String,
    val family: String = "Other",
)

@Serializable
data class LaptopSessionDto(
    @SerialName("conversation_id") val conversationId: String,
    val title: String = "",
    val status: String = "idle",
    @SerialName("last_role") val lastRole: String = "",
    @SerialName("last_snippet") val lastSnippet: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class LaptopCommandResultDto(
    val id: String,
    val action: String = "",
    @SerialName("conversation_id") val conversationId: String? = null,
    val status: String = "",
    val output: String = "",
    @SerialName("finished_at") val finishedAt: String = "",
)

@Serializable
data class LaptopStatusDto(
    val online: Boolean = false,
    @SerialName("last_seen_at") val lastSeenAt: String? = null,
    val hostname: String? = null,
    @SerialName("tailscale_dns_name") val tailscaleDnsName: String? = null,
    @SerialName("vnc_ready") val vncReady: Boolean = false,
    @SerialName("vnc_ws_url") val vncWsUrl: String? = null,
    @SerialName("vnc_ws_token") val vncWsToken: String? = null,
    @SerialName("active_agy_count") val activeAgyCount: Int = 0,
    val sessions: List<LaptopSessionDto> = emptyList(),
    @SerialName("recent_commands") val recentCommands: List<LaptopCommandResultDto> = emptyList(),
)

@Serializable
data class LaptopInterveneIn(
    val action: String,
    @SerialName("conversation_id") val conversationId: String? = null,
    val prompt: String? = null,
)

@Serializable
data class LaptopInterveneOut(
    @SerialName("command_id") val commandId: String,
    val status: String,
)
