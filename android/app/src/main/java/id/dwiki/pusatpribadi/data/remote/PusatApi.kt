package id.dwiki.pusatpribadi.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import retrofit2.Response
import retrofit2.http.PUT
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface PusatApi {
    @retrofit2.http.Multipart
    @POST("v1/scans")
    suspend fun uploadScan(
        @retrofit2.http.Part("client_id") clientId: okhttp3.RequestBody,
        @retrofit2.http.Part("folder") folder: okhttp3.RequestBody,
        @retrofit2.http.Part("title") title: okhttp3.RequestBody,
        @retrofit2.http.Part("pages") pages: okhttp3.RequestBody,
        @retrofit2.http.Part pdf: okhttp3.MultipartBody.Part,
        @retrofit2.http.Part thumb: okhttp3.MultipartBody.Part?,
    ): ScanDto

    @GET("v1/scans")
    suspend fun scans(@Query("folder") folder: String? = null): List<ScanDto>

    @GET("v1/scans/summary")
    suspend fun scanSummary(): ScanSummaryDto

    @retrofit2.http.Streaming
    @GET("v1/scans/{id}/pdf")
    suspend fun scanPdf(@Path("id") id: Long): okhttp3.ResponseBody

    @GET("v1/scans/{id}/thumb")
    suspend fun scanThumb(@Path("id") id: Long): okhttp3.ResponseBody

    @PATCH("v1/scans/{id}")
    suspend fun patchScan(@Path("id") id: Long, @Body body: ScanPatch): ScanDto

    @retrofit2.http.Multipart
    @POST("v1/scans/{id}/pages")
    suspend fun appendScanPages(
        @Path("id") id: Long,
        @retrofit2.http.Part pdf: okhttp3.MultipartBody.Part,
    ): ScanDto

    @DELETE("v1/scans/{id}")
    suspend fun deleteScan(@Path("id") id: Long): Response<Unit>

    @GET("v1/scan-folders")
    suspend fun scanFolders(): List<ScanFolderDto>

    @POST("v1/scan-folders")
    suspend fun createScanFolder(@Body body: ScanFolderCreate): ScanFolderDto

    @PATCH("v1/scan-folders/{id}")
    suspend fun patchScanFolder(@Path("id") id: Long, @Body body: ScanFolderPatch): ScanFolderDto

    @DELETE("v1/scan-folders/{id}")
    suspend fun deleteScanFolder(
        @Path("id") id: Long,
        @Query("move_docs_to") moveDocsTo: String? = null,
    ): Response<Unit>

    @GET("v1/tasks")
    suspend fun tasks(@Query("state") state: String): List<TaskDto>

    @POST("v1/tasks/parse")
    suspend fun parseTask(@Body body: TaskTextIn): TaskPreviewDto

    @POST("v1/tasks")
    suspend fun createTask(@Body body: TaskCreateIn): TaskDto

    @PATCH("v1/tasks/{id}")
    suspend fun patchTask(@Path("id") id: Long, @Body body: TaskPatchIn): TaskDto

    @DELETE("v1/tasks/{id}")
    suspend fun deleteTask(@Path("id") id: Long): Response<Unit>

    @GET("v1/task-sources")
    suspend fun taskSources(): List<TaskSourceDto>

    @POST("v1/task-sources")
    suspend fun saveTaskSource(@Body body: TaskSourceIn): TaskSourceDto

    @POST("v1/task-sources/moodle-login")
    suspend fun moodleLoginTaskSource(@Body body: MoodleLoginIn): TaskSourceDto

    @POST("v1/task-sources/{id}/sync")
    suspend fun syncTaskSource(@Path("id") id: Long): TaskSourceDto

    @GET("v1/summary")
    suspend fun summary(@Query("period") period: String, @Query("date") date: String): SummaryDto

    @GET("v1/transactions")
    suspend fun transactions(
        @Query("from") from: String? = null,
        @Query("to") to: String? = null,
        @Query("category") category: String? = null,
        @Query("kind") kind: String? = null,
        @Query("limit") limit: Int = 50,
        @Query("before_id") beforeId: Long? = null,
        @Query("q") q: String? = null,
    ): List<TransactionDto>

    @GET("v1/notes/suggest")
    suspend fun noteSuggest(@Query("prefix") prefix: String, @Query("kind") kind: String): List<NoteSuggestionDto>

    @PATCH("v1/transactions/{id}")
    suspend fun patchTransaction(@Path("id") id: Long, @Body body: JsonObject): TransactionDto

    @DELETE("v1/transactions/{id}")
    suspend fun deleteTransaction(@Path("id") id: Long): Response<Unit>

    @GET("v1/goals")
    suspend fun goals(): List<GoalDto>

    @POST("v1/goals")
    suspend fun createGoal(@Body body: GoalIn): GoalDto

    @PATCH("v1/goals/{id}")
    suspend fun patchGoal(@Path("id") id: Long, @Body body: GoalPatchIn): GoalDto

    @GET("v1/investments")
    suspend fun investments(): InvestmentsDto

    @GET("v1/assets")
    suspend fun assets(): AssetsDto

    @GET("v1/server")
    suspend fun serverStats(): ServerStatsDto

    @POST("v1/server/actions/{id}")
    suspend fun serverAction(@Path("id") id: String): ServerActionDto

    @PUT("v1/assets/{name}/balance")
    suspend fun setAssetBalance(@Path("name") name: String, @Body body: BalanceIn)

    @POST("v1/raw-notifications/choice")
    suspend fun postChoice(@Body body: ChoiceIn): ChoiceOut

    @GET("v1/inbox")
    suspend fun inbox(): List<InboxItemDto>

    @POST("v1/inbox/{id}/done")
    suspend fun inboxDone(@Path("id") id: Long): retrofit2.Response<Unit>

    @POST("v1/inbox/hermes/{id}/done")
    suspend fun inboxHermesDone(@Path("id") id: Long): retrofit2.Response<Unit>

    @GET("v1/hermes/sessions")
    suspend fun hermesSessions(): List<HermesSessionDto>

    @POST("v1/hermes/sessions")
    suspend fun createHermesSession(@Body body: HermesSessionCreateIn = HermesSessionCreateIn()): HermesSessionDto

    @PATCH("v1/hermes/sessions/{id}")
    suspend fun renameHermesSession(@Path("id") id: Long, @Body body: HermesSessionPatchIn): HermesSessionDto

    @DELETE("v1/hermes/sessions/{id}")
    suspend fun deleteHermesSession(@Path("id") id: Long): Response<Unit>

    @POST("v1/hermes/chat")
    suspend fun hermesChat(@Body body: HermesChatIn): List<HermesMessageDto>

    @retrofit2.http.Multipart
    @POST("v1/hermes/attachments")
    suspend fun uploadHermesAttachment(
        @retrofit2.http.Part file: okhttp3.MultipartBody.Part,
    ): AttachmentDto

    @GET("v1/hermes/attachments")
    suspend fun hermesAttachments(): List<AttachmentDto>

    @GET("v1/hermes/messages")
    suspend fun hermesMessages(
        @Query("session_id") sessionId: Long? = null,
        @Query("after_id") afterId: Long = 0,
        @Query("limit") limit: Int = 50,
    ): List<HermesMessageDto>

    @POST("v1/hermes/confirmations/{id}/approve")
    suspend fun hermesApprove(@Path("id") id: Long): HermesDecisionDto

    @POST("v1/hermes/confirmations/{id}/reject")
    suspend fun hermesReject(@Path("id") id: Long): HermesDecisionDto

    @GET("v1/hermes/status")
    suspend fun hermesStatus(): HermesStatusDto

    @POST("v1/review/email/{id}")
    suspend fun resolveEmailReview(@Path("id") id: Long, @Body body: ReviewActionIn): ReviewResultDto

    @GET("v1/wallets")
    suspend fun wallets(): List<WalletDto>

    @GET("v1/categories")
    suspend fun categories(@retrofit2.http.Query("kind") kind: String): List<CategoryDto>

    @POST("v1/categories/{id}/undo")
    suspend fun undoCategory(@retrofit2.http.Path("id") id: Long): retrofit2.Response<Unit>

    @GET("v1/review")
    suspend fun review(): List<ReviewItemDto>

    @GET("v1/review/dismissed")
    suspend fun reviewDismissed(): List<ReviewItemDto>

    @POST("v1/review/{id}/restore")
    suspend fun restoreReview(@Path("id") id: Long): retrofit2.Response<Unit>

    @POST("v1/review/{id}")
    suspend fun resolveReview(@Path("id") id: Long, @Body body: ReviewActionIn): ReviewResultDto

    @POST("v1/entries")
    suspend fun postEntry(@Body body: EntryRequest): EntryResultDto

    @retrofit2.http.Multipart
    @POST("v1/receipts/parse")
    suspend fun parseReceipt(
        @retrofit2.http.Part image: okhttp3.MultipartBody.Part,
    ): ReceiptParseOut

    @POST("v1/entries/receipt")
    suspend fun saveReceiptEntry(@Body body: ReceiptSaveIn): ReceiptSaveOut

    @GET("v1/settings")
    suspend fun appSettings(): AppSettingsDto

    @PUT("v1/settings")
    suspend fun putAppSettings(@Body body: AppSettingsDto): AppSettingsDto

    @POST("v1/raw-notifications")
    suspend fun postRaw(@Body b: RawBatchIn): RawBatchOut

    @POST("v1/raw-notifications/note")
    suspend fun postNote(@Body body: RawNoteIn): RawNoteOut

    @GET("v1/keep/notes")
    suspend fun keepNotes(
        @Query("archived") archived: Boolean = false,
        @Query("label") label: String = "",
        @Query("q") q: String = "",
    ): List<KeepNoteDto>

    @POST("v1/keep/notes")
    suspend fun createKeepNote(@Body body: KeepNoteCreateIn): KeepNoteDto

    @PATCH("v1/keep/notes/{id}")
    suspend fun patchKeepNote(@Path("id") id: Long, @Body body: JsonObject): KeepNoteDto

    @DELETE("v1/keep/notes/{id}")
    suspend fun deleteKeepNote(@Path("id") id: Long): Response<Unit>

    @GET("v1/keep/status")
    suspend fun keepStatus(): KeepStatusDto

    @POST("v1/keep/sync")
    suspend fun syncKeep(): KeepSyncDto

    @GET("v1/preferences")
    suspend fun preferences(): PreferencesOut

    @PUT("v1/preferences")
    suspend fun putPreferences(@Body body: PreferencesIn): PreferencesOut

    @GET("v1/health")
    suspend fun health(): Health

    @GET("v1/agent/status")
    suspend fun agentStatus(): AgentStatusDto

    @GET("v1/agent/models")
    suspend fun listAgentModels(): List<AgentModelDto>

    @GET("v1/laptop/status")
    suspend fun laptopStatus(): LaptopStatusDto

    @POST("v1/laptop/intervene")
    suspend fun laptopIntervene(@Body body: LaptopInterveneIn): LaptopInterveneOut

    @GET("v1/agent/sessions")
    suspend fun listAgentSessions(@Query("kind") kind: String = "chat"): List<AgentSessionDto>

    @POST("v1/agent/sessions")
    suspend fun createAgentSession(@Body body: AgentSessionCreateIn = AgentSessionCreateIn()): AgentSessionDto

    @PATCH("v1/agent/sessions/{id}")
    suspend fun patchAgentSession(@Path("id") id: String, @Body body: AgentSessionPatchIn): AgentSessionDto

    @DELETE("v1/agent/sessions/{id}")
    suspend fun deleteAgentSession(@Path("id") id: String)

    @GET("v1/agent/sessions/{id}/messages")
    suspend fun listAgentMessages(@Path("id") id: String): List<AgentMessageDto>

    @POST("v1/agent/sessions/{id}/messages")
    suspend fun sendAgentMessage(@Path("id") id: String, @Body body: AgentMessageIn): AgentAcceptedOut

    @POST("v1/agent/sessions/{id}/cancel")
    suspend fun cancelAgentSession(@Path("id") id: String): AgentCancelOut

    @GET("v1/agent/sessions/{id}/summary-items")
    suspend fun getAgentSummaryItems(@Path("id") id: String): AgentSummaryItemsDto

    @GET("v1/agent/sessions/{id}/file-preview")
    suspend fun getAgentFilePreview(@Path("id") id: String, @Query("path") path: String): AgentFilePreviewDto

    @GET("v1/agent/approvals")
    suspend fun listAgentApprovals(@Query("status") status: String = "pending"): List<AgentApprovalDto>

    @POST("v1/agent/approvals/{id}/resolve")
    suspend fun resolveAgentApproval(@Path("id") id: String, @Body body: AgentApprovalResolveIn): AgentApprovalDto

    @GET("v1/agent/crons")
    suspend fun listAgentCrons(): List<AgentCronDto>

    @POST("v1/agent/crons")
    suspend fun createAgentCron(@Body body: AgentCronCreateIn): AgentCronDto

    @PATCH("v1/agent/crons/{id}")
    suspend fun patchAgentCron(@Path("id") id: String, @Body body: AgentCronPatchIn): AgentCronDto

    @DELETE("v1/agent/crons/{id}")
    suspend fun deleteAgentCron(@Path("id") id: String)

    @POST("v1/agent/crons/{id}/run-now")
    suspend fun runAgentCronNow(@Path("id") id: String): AgentAcceptedOut
}

@Serializable
data class PreferencesIn(
    val payload: JsonObject,
)

@Serializable
data class PreferencesOut(
    val payload: JsonObject = JsonObject(emptyMap()),
    @SerialName("updated_at") val updatedAt: String? = null,
)
