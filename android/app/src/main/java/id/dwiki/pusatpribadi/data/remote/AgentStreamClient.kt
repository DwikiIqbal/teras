package id.dwiki.pusatpribadi.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

sealed interface AgentStreamEvent {
    data class Thought(val text: String) : AgentStreamEvent
    data class Token(val text: String) : AgentStreamEvent
    data class ToolCall(val name: String, val args: String) : AgentStreamEvent
    data class ToolResult(val name: String, val output: String) : AgentStreamEvent
    data class ApprovalRequired(
        val approvalId: String,
        val sessionId: String,
        val toolName: String,
        val summary: String,
        val riskLevel: String,
    ) : AgentStreamEvent
    data class Status(val status: String, val message: String? = null) : AgentStreamEvent
    data class Error(val message: String) : AgentStreamEvent
    data class Done(val status: String) : AgentStreamEvent
}

open class AgentStreamClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .build(),
    private val localStreamProvider: ((String) -> Flow<AgentStreamEvent>)? = null,
) {
    private val json = Json { ignoreUnknownKeys = true }

    open fun streamSession(baseUrl: String, token: String, sessionId: String): Flow<AgentStreamEvent> {
        if (baseUrl == id.dwiki.pusatpribadi.data.local.LocalPusatApi.LOCAL_BASE_URL && localStreamProvider != null) {
            return localStreamProvider.invoke(sessionId)
        }
        return streamRemoteSse(baseUrl, token, sessionId)
    }

    private fun streamRemoteSse(baseUrl: String, token: String, sessionId: String): Flow<AgentStreamEvent> = callbackFlow {
        val encodedId = URLEncoder.encode(sessionId, Charsets.UTF_8.name())
        val url = "${baseUrl.trimEnd('/')}/v1/agent/sessions/$encodedId/stream"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "text/event-stream")
            .build()

        val call = client.newCall(req)
        val job = launch(Dispatchers.IO) {
            try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful) {
                        trySend(AgentStreamEvent.Error("Stream HTTP ${resp.code}"))
                        close()
                        return@use
                    }
                    val source = resp.body?.source()
                    if (source == null) {
                        close()
                        return@use
                    }
                    var eventName = ""
                    val dataBuf = StringBuilder()
                    while (!call.isCanceled() && !source.exhausted()) {
                        val line = source.readUtf8Line() ?: break
                        when {
                            line.startsWith(":") -> continue
                            line.startsWith("event:") -> eventName = line.removePrefix("event:").trim()
                            line.startsWith("data:") -> {
                                if (dataBuf.isNotEmpty()) dataBuf.append('\n')
                                dataBuf.append(line.removePrefix("data:").trim())
                            }
                            line.isBlank() -> {
                                if (dataBuf.isNotEmpty()) {
                                    parseEvent(eventName, dataBuf.toString())?.let { trySend(it) }
                                    eventName = ""
                                    dataBuf.clear()
                                }
                            }
                        }
                    }
                    if (dataBuf.isNotEmpty()) {
                        parseEvent(eventName, dataBuf.toString())?.let { trySend(it) }
                    }
                }
                close()
            } catch (t: Throwable) {
                if (!call.isCanceled()) {
                    trySend(AgentStreamEvent.Error(t.message ?: "Stream disconnected"))
                }
                close()
            }
        }
        awaitClose {
            call.cancel()
            job.cancel()
        }
    }

    private fun parseEvent(eventName: String, rawData: String): AgentStreamEvent? {
        val obj: JsonObject = runCatching { json.parseToJsonElement(rawData).jsonObject }.getOrNull() ?: return null
        val type = eventName.ifBlank { obj["type"]?.jsonPrimitive?.contentOrNull.orEmpty() }
        return when (type) {
            "thought" -> AgentStreamEvent.Thought(obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty())
            "token" -> AgentStreamEvent.Token(obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty())
            "tool_call" -> AgentStreamEvent.ToolCall(
                name = obj["name"]?.jsonPrimitive?.contentOrNull ?: "tool",
                args = obj["args"]?.toString().orEmpty(),
            )
            "tool_result" -> AgentStreamEvent.ToolResult(
                name = obj["name"]?.jsonPrimitive?.contentOrNull ?: "tool",
                output = obj["output"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
            "approval_required" -> AgentStreamEvent.ApprovalRequired(
                approvalId = obj["approval_id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                sessionId = obj["session_id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                toolName = obj["tool_name"]?.jsonPrimitive?.contentOrNull ?: "tool",
                summary = obj["summary"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                riskLevel = obj["risk_level"]?.jsonPrimitive?.contentOrNull ?: "write",
            )
            "status" -> AgentStreamEvent.Status(
                status = obj["status"]?.jsonPrimitive?.contentOrNull ?: "idle",
                message = obj["message"]?.jsonPrimitive?.contentOrNull,
            )
            "error" -> AgentStreamEvent.Error(obj["message"]?.jsonPrimitive?.contentOrNull ?: "Agent error")
            "done" -> AgentStreamEvent.Done(obj["status"]?.jsonPrimitive?.contentOrNull ?: "idle")
            else -> null
        }
    }
}
