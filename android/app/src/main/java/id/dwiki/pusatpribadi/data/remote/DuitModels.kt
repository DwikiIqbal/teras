package id.dwiki.pusatpribadi.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

@Serializable
data class DateRange(val start: String, val end: String)

@Serializable
data class PreviousRange(val start: String, val end: String, val spent: Long, val income: Long = 0)

@Serializable
data class CategoryShare(
    val name: String,
    val amount: Long,
    val share: Double,
    @SerialName("colour_token") val colourToken: String = "gray/charcoal",
)

@Serializable
data class ArcShare(val name: String, val share: Double)

@Serializable
data class WeekPair(
    val label: String,
    val current: Long,
    val previous: Long,
    val start: String = "",
    val end: String = "",
    val income: Long = 0,
    @SerialName("previous_income") val previousIncome: Long = 0,
)

@Serializable
data class SummaryDto(
    val period: String,
    val range: DateRange,
    val spent: Long,
    val income: Long,
    @SerialName("spent_this_week") val spentThisWeek: Long,
    @SerialName("spent_today") val spentToday: Long,
    val previous: PreviousRange,
    @SerialName("change_pct") val changePct: Double? = null,
    val categories: List<CategoryShare> = emptyList(),
    val arc: List<ArcShare> = emptyList(),
    val weeks: List<WeekPair> = emptyList(),
    @SerialName("needs_review") val needsReview: Int = 0,
    @SerialName("income_change_pct") val incomeChangePct: Double? = null,
    @SerialName("income_categories") val incomeCategories: List<CategoryShare> = emptyList(),
    val budget: BudgetDto? = null,
    val days: List<DayDto> = emptyList(),
    @SerialName("previous_days") val previousDays: List<DayDto> = emptyList(),
) {
    /** Money in minus money out for the period (transfers and investments never count). */
    val net: Long get() = income - spent
}

@Serializable
data class TransactionDto(
    val id: Long,
    @SerialName("occurred_at") val occurredAt: String,
    val wallet: String,
    val direction: String,
    @SerialName("amount_idr") val amountIdr: Long,
    val counterparty: String? = null,
    val category: String? = null,
    val kind: String,
    @SerialName("investment_type") val investmentType: String? = null,
    @SerialName("goal_id") val goalId: Long? = null,
    val source: String,
    val note: String? = null,
    @SerialName("to_wallet") val toWallet: String? = null,
    @SerialName("to_amount_idr") val toAmountIdr: Long? = null,
)

@Serializable
data class GoalStatusDto(
    @SerialName("progress_idr") val progressIdr: Long,
    @SerialName("target_idr") val targetIdr: Long,
    val pct: Double,
    val state: String,
)

@Serializable
data class GoalDto(
    val id: Long,
    val type: String,
    val name: String,
    @SerialName("target_idr") val targetIdr: Long,
    val category: String? = null,
    val deadline: String? = null,
    val archived: Boolean = false,
    val status: GoalStatusDto,
)

@Serializable
data class GoalIn(
    val type: String,
    val name: String,
    @SerialName("target_idr") val targetIdr: Long,
    val category: String? = null,
    val deadline: String? = null,
)

@Serializable
data class GoalPatchIn(
    val name: String? = null,
    @SerialName("target_idr") val targetIdr: Long? = null,
    val category: String? = null,
    val deadline: String? = null,
    val archived: Boolean? = null,
)

@Serializable
data class BibitDto(
    @SerialName("balance_idr") val balanceIdr: Long? = null,
    @SerialName("as_of") val asOf: String? = null,
    @SerialName("net_in") val netIn: Long = 0,
)

@Serializable
data class ReptileDto(
    @SerialName("capital_in") val capitalIn: Long = 0,
    @SerialName("profit_received") val profitReceived: Long = 0,
    @SerialName("stock_value") val stockValue: Long? = null,
    @SerialName("stock_as_of") val stockAsOf: String? = null,
)

@Serializable
data class MovementDto(
    val id: Long,
    @SerialName("occurred_at") val occurredAt: String,
    @SerialName("investment_type") val investmentType: String? = null,
    @SerialName("amount_idr") val amountIdr: Long,
    val counterparty: String? = null,
)

@Serializable
data class InvestmentsDto(
    val bibit: BibitDto,
    val reptile: ReptileDto,
    val stockbit: NetInDto = NetInDto(),
    val emas: NetInDto = NetInDto(),
    val movements: List<MovementDto> = emptyList(),
)

/** Money put in minus taken out for an investment account (Stockbit, EmasDigi). */
@Serializable
data class NetInDto(@SerialName("net_in") val netIn: Long = 0)

@Serializable
data class ReviewItemDto(
    val id: Long,
    /** "notification" or "email"; ids are only unique within one source. */
    val source: String = "notification",
    val `package`: String,
    val title: String,
    val text: String,
    @SerialName("big_text") val bigText: String? = null,
    @SerialName("posted_at") val postedAt: String,
)

@Serializable
data class NoteSuggestionDto(val note: String, val category: String? = null)

@Serializable
data class ReviewActionIn(
    val action: String,
    val direction: String? = null,
    @SerialName("amount_idr") val amountIdr: Long? = null,
    val counterparty: String? = null,
    val category: String? = null,
)

@Serializable
data class ReviewResultDto(val id: Long, val status: String, @SerialName("transaction_id") val transactionId: Long? = null)

@Serializable
data class EntryRequest(
    val type: String,
    val text: String? = null,
    @SerialName("amount_idr") val amountIdr: Long? = null,
    val direction: String? = null,
    val date: String? = null,
    @SerialName("goal_id") val goalId: Long? = null,
    val note: String? = null,
    val wallet: String? = null,
    val category: String? = null,
    @SerialName("from_wallet") val fromWallet: String? = null,
    @SerialName("to_wallet") val toWallet: String? = null,
)

@Serializable
data class WalletDto(val id: Long, val name: String, val kind: String)

@Serializable
data class CategoryDto(
    val id: Long = 0,
    val name: String,
    @SerialName("colour_token") val colourToken: String,
    val icon: String,
    val kind: String,
    @SerialName("created_by") val createdBy: String = "system",
)

@Serializable
data class EntryResultDto(val id: Long, val type: String)

@Serializable
data class AssetItemDto(
    val name: String,
    val group: String,
    @SerialName("balance_idr") val balanceIdr: Long,
    val wallet: String? = null,
    @SerialName("change_today_idr") val changeTodayIdr: Long = 0,
    @SerialName("needs_opening") val needsOpening: Boolean = false,
)

/** Monthly budget and pace (spec 2026-12-12 §7). */
@Serializable
data class BudgetDto(
    val amount: Long? = null,
    @SerialName("used_pct") val usedPct: Double? = null,
    @SerialName("elapsed_pct") val elapsedPct: Double = 0.0,
    val pace: String? = null,
)

@Serializable
data class DayDto(val date: String, val spent: Long)

@Serializable
data class BalanceIn(@SerialName("balance_idr") val balanceIdr: Long)

/** The owner's pick on the floating quick card. */
@Serializable
data class ChoiceIn(
    @SerialName("package") val pkg: String,
    @SerialName("notification_key") val notificationKey: String,
    @SerialName("posted_at") val postedAt: String,
    val kind: String,
    val note: String? = null,
    val category: String? = null,
    @SerialName("target_wallet") val targetWallet: String? = null,
    @SerialName("amount_idr") val amountIdr: Long? = null,
)

@Serializable
data class ChoiceOut(@SerialName("raw_id") val rawId: Long, @SerialName("transaction_id") val transactionId: Long? = null)

/** Account balances imported from the owner's Money Manager backup. */
@Serializable
data class AssetsDto(
    @SerialName("total_idr") val totalIdr: Long = 0,
    @SerialName("change_today_idr") val changeTodayIdr: Long = 0,
    @SerialName("as_of") val asOf: String? = null,
    val items: List<AssetItemDto> = emptyList(),
)

/** A Gmail-only transaction or Hermes proactive event polled via /v1/inbox. */
@Serializable
data class InboxItemDto(
    val id: Long,
    val kind: String = "gmail",
    @SerialName("transaction_id") val transactionId: Long? = null,
    @SerialName("summary_line") val summaryLine: String,
    val body: String? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("undo_category_id") val undoCategoryId: Long? = null,
)

@Serializable
data class AppSettingsDto(
    @SerialName("llm_enabled") val llmEnabled: Boolean,
    /** Not encoded when null (no encodeDefaults), so a toggle never clears the budget; 0 clears it. */
    @SerialName("budget_monthly_idr") val budgetMonthlyIdr: Long? = null,
)

/**
 * A transaction edit. Only the chosen fields are sent; `goal_id: null` (unlink) is sent only when [unlinkGoal],
 * and `counterparty: null` / `note: null` are sent only when [clearCounterparty] / [clearNote].
 * Built by hand because the server distinguishes omitted fields from explicit nulls via `model_fields_set`.
 */
data class TxPatch(
    val category: String? = null,
    val remember: Boolean = true,
    val applyPast: Boolean = false,
    val kind: String? = null,
    val investmentType: String? = null,
    val goalId: Long? = null,
    val unlinkGoal: Boolean = false,
    val note: String? = null,
    val clearNote: Boolean = false,
    /** With kind "transfer": the wallet the money went to (debit) or came from (credit). */
    val otherWallet: String? = null,
    val amountIdr: Long? = null,
    val toAmountIdr: Long? = null,
    val counterparty: String? = null,
    val clearCounterparty: Boolean = false,
    val wallet: String? = null,
    val direction: String? = null,
    val occurredAt: String? = null,
) {
    fun isEmpty(): Boolean =
        category == null &&
            kind == null &&
            investmentType == null &&
            goalId == null &&
            !unlinkGoal &&
            note == null &&
            !clearNote &&
            otherWallet == null &&
            amountIdr == null &&
            toAmountIdr == null &&
            counterparty == null &&
            !clearCounterparty &&
            wallet == null &&
            direction == null &&
            occurredAt == null

    fun toJson(): JsonObject = buildJsonObject {
        category?.let { put("category", JsonPrimitive(it)) }
        kind?.let { put("kind", JsonPrimitive(it)) }
        investmentType?.let { put("investment_type", JsonPrimitive(it)) }
        if (category != null || kind != null) put("remember", JsonPrimitive(remember))
        if (category != null && applyPast) put("apply_past", JsonPrimitive(true))
        when {
            unlinkGoal -> put("goal_id", JsonNull)
            goalId != null -> put("goal_id", JsonPrimitive(goalId))
        }
        when {
            clearNote -> put("note", JsonNull)
            note != null -> put("note", JsonPrimitive(note))
        }
        otherWallet?.let { put("other_wallet", JsonPrimitive(it)) }
        amountIdr?.let { put("amount_idr", JsonPrimitive(it)) }
        toAmountIdr?.let { put("to_amount_idr", JsonPrimitive(it)) }
        when {
            clearCounterparty -> put("counterparty", JsonNull)
            counterparty != null -> put("counterparty", JsonPrimitive(counterparty))
        }
        wallet?.let { put("wallet", JsonPrimitive(it)) }
        direction?.let { put("direction", JsonPrimitive(it)) }
        occurredAt?.let { put("occurred_at", JsonPrimitive(it)) }
    }
}

typealias TxPatchRequest = TxPatch
