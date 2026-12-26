package id.dwiki.pusatpribadi.data

import id.dwiki.pusatpribadi.data.remote.PusatApi
import id.dwiki.pusatpribadi.data.remote.ServerActionDto
import id.dwiki.pusatpribadi.data.remote.ServerStatsDto
import kotlinx.coroutines.CancellationException

/** The Server page: live stats (never cached, they are only useful fresh) and the agent's fixed actions. */
class ServerRepository(private val api: suspend () -> PusatApi?) {
    suspend fun stats(): Result<ServerStatsDto> = call { it.serverStats() }
    suspend fun action(id: String): Result<ServerActionDto> = call { it.serverAction(id) }

    private suspend fun <T> call(block: suspend (PusatApi) -> T): Result<T> = try {
        val client = api() ?: throw NotConfiguredException()
        Result.success(block(client))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(Exception(apiErrorMessage(e), e))
    }
}
