package id.dwiki.pusatpribadi.data

import id.dwiki.pusatpribadi.data.remote.AppSettingsDto
import id.dwiki.pusatpribadi.data.remote.AssetsDto
import id.dwiki.pusatpribadi.data.remote.CategoryDto
import id.dwiki.pusatpribadi.data.remote.EntryRequest
import id.dwiki.pusatpribadi.data.remote.WalletDto
import id.dwiki.pusatpribadi.data.remote.EntryResultDto
import id.dwiki.pusatpribadi.data.remote.GoalDto
import id.dwiki.pusatpribadi.data.remote.GoalIn
import id.dwiki.pusatpribadi.data.remote.GoalPatchIn
import id.dwiki.pusatpribadi.data.remote.InvestmentsDto
import id.dwiki.pusatpribadi.data.remote.NoteSuggestionDto
import id.dwiki.pusatpribadi.data.remote.PusatApi
import id.dwiki.pusatpribadi.data.remote.ReviewActionIn
import id.dwiki.pusatpribadi.data.remote.ReviewItemDto
import id.dwiki.pusatpribadi.data.remote.ReviewResultDto
import id.dwiki.pusatpribadi.data.remote.SummaryDto
import id.dwiki.pusatpribadi.data.remote.TransactionDto
import id.dwiki.pusatpribadi.data.remote.TxPatch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import retrofit2.HttpException
import java.time.LocalDate

enum class Period(val api: String) { WEEK("week"), MONTH("month"), YEAR("year") }

/** Money screens' data: cached copy first, then the server; writes go straight to the server (spec §15). */
class DuitRepository(
    private val api: suspend () -> PusatApi?,
    private val cache: JsonCache,
) {
    /** current = the period holding today; past periods are cached under their own date so offline never mixes them. */
    fun summary(period: Period, date: LocalDate, current: Boolean = true): Flow<Loadable<SummaryDto>> =
        cached(if (current) "summary:${period.api}" else "summary:${period.api}:$date", SummaryDto.serializer()) {
            it.summary(period.api, date.toString())
        }

    fun recent(limit: Int = 50): Flow<Loadable<List<TransactionDto>>> =
        cached("transactions:recent:$limit", TXS) { it.transactions(limit = limit) }

    fun goals(): Flow<Loadable<List<GoalDto>>> = cached("goals", GOALS) { it.goals() }
    fun investments(): Flow<Loadable<InvestmentsDto>> = cached("investments", InvestmentsDto.serializer()) { it.investments() }
    fun assets(): Flow<Loadable<AssetsDto>> = cached("assets", AssetsDto.serializer()) { it.assets() }
    fun review(): Flow<Loadable<List<ReviewItemDto>>> = cached("review", REVIEW) { it.review() }

    /** Transactions in [from, to] (inclusive dates), optionally one kind/category. */
    suspend fun transactionsIn(from: LocalDate, to: LocalDate, kind: String? = null, category: String? = null,
                               limit: Int = 100): Result<List<TransactionDto>> =
        call { it.transactions(from = from.toString(), to = to.toString(), category = category, kind = kind, limit = limit) }

    suspend fun transactionsPage(beforeId: Long?, limit: Int = 50, category: String? = null): Result<List<TransactionDto>> =
        call { it.transactions(category = category, limit = limit, beforeId = beforeId) }

    /** All-history search over note and counterparty; ignores the shown period. */
    suspend fun searchTransactions(q: String, limit: Int = 50): Result<List<TransactionDto>> =
        call { it.transactions(limit = limit, q = q) }

    suspend fun noteSuggestions(prefix: String, kind: String): Result<List<NoteSuggestionDto>> =
        call { it.noteSuggest(prefix, kind) }

    suspend fun dismissedReview(): Result<List<ReviewItemDto>> = call { it.reviewDismissed() }

    suspend fun restoreReview(id: Long): Result<Unit> = call {
        val r = it.restoreReview(id)
        if (!r.isSuccessful) throw HttpException(r)
    }

    suspend fun patchTransaction(id: Long, patch: TxPatch): Result<TransactionDto> =
        call { it.patchTransaction(id, patch.toJson()) }

    suspend fun deleteTransaction(id: Long): Result<Unit> = call {
        val r = it.deleteTransaction(id)
        if (!r.isSuccessful) throw HttpException(r)
    }

    suspend fun createGoal(body: GoalIn): Result<GoalDto> = call { it.createGoal(body) }
    suspend fun patchGoal(id: Long, body: GoalPatchIn): Result<GoalDto> = call { it.patchGoal(id, body) }
    suspend fun resolveReview(id: Long, body: ReviewActionIn, source: String = "notification"): Result<ReviewResultDto> =
        call { if (source == "email") it.resolveEmailReview(id, body) else it.resolveReview(id, body) }
    suspend fun postEntry(body: EntryRequest): Result<EntryResultDto> = call { it.postEntry(body) }
    suspend fun wallets(): Result<List<WalletDto>> = call { it.wallets() }
    suspend fun categories(kind: String): Result<List<CategoryDto>> = call { it.categories(kind) }
    suspend fun appSettings(): Result<AppSettingsDto> = call { it.appSettings() }
    suspend fun setAssetBalance(name: String, balanceIdr: Long): Result<Unit> =
        call { it.setAssetBalance(name, id.dwiki.pusatpribadi.data.remote.BalanceIn(balanceIdr)) }
    suspend fun setBudget(llmEnabled: Boolean, budgetIdr: Long): Result<AppSettingsDto> =
        call { it.putAppSettings(AppSettingsDto(llmEnabled, budgetIdr)) }
    suspend fun setLlmEnabled(on: Boolean): Result<AppSettingsDto> = call { it.putAppSettings(AppSettingsDto(on)) }

    private fun <T> cached(key: String, serializer: KSerializer<T>, fetch: suspend (PusatApi) -> T): Flow<Loadable<T>> = flow {
        val old = cache.get(key)?.let { runCatching { apiJson.decodeFromString(serializer, it) }.getOrNull() }
        emit(Loadable(old, loading = true, error = null))
        try {
            val client = api() ?: throw NotConfiguredException()
            val fresh = fetch(client)
            cache.put(key, apiJson.encodeToString(serializer, fresh))
            emit(Loadable(fresh, loading = false, error = null))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emit(Loadable(old, loading = false, error = apiErrorMessage(e)))
        }
    }

    private suspend fun <T> call(block: suspend (PusatApi) -> T): Result<T> = try {
        val client = api() ?: throw NotConfiguredException()
        Result.success(block(client))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(Exception(apiErrorMessage(e), e))
    }

    companion object {
        private val TXS = ListSerializer(TransactionDto.serializer())
        private val GOALS = ListSerializer(GoalDto.serializer())
        private val REVIEW = ListSerializer(ReviewItemDto.serializer())
    }
}
