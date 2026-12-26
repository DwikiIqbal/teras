package id.dwiki.pusatpribadi.data

import id.dwiki.pusatpribadi.data.remote.MoodleLoginIn
import id.dwiki.pusatpribadi.data.remote.PusatApi
import id.dwiki.pusatpribadi.data.remote.TaskCreateIn
import id.dwiki.pusatpribadi.data.remote.TaskDto
import id.dwiki.pusatpribadi.data.remote.TaskPatchIn
import id.dwiki.pusatpribadi.data.remote.TaskPreviewDto
import id.dwiki.pusatpribadi.data.remote.TaskTextIn
import id.dwiki.pusatpribadi.data.remote.TaskSourceDto
import id.dwiki.pusatpribadi.data.remote.TaskSourceIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import retrofit2.HttpException

class TugasRepository(
    private val api: suspend () -> PusatApi?,
    private val cache: JsonCache,
) {
    fun open(): Flow<Loadable<List<TaskDto>>> = cached(KEY_OPEN, TASKS) { it.tasks("open") }
    fun done(): Flow<Loadable<List<TaskDto>>> = cached(KEY_DONE, TASKS) { it.tasks("done") }
    fun sources(): Flow<Loadable<List<TaskSourceDto>>> = cached(KEY_SOURCES, SOURCES) { it.taskSources() }

    suspend fun saveTaskSource(body: TaskSourceIn): Result<TaskSourceDto> = call { it.saveTaskSource(body) }
    suspend fun moodleLoginTaskSource(body: MoodleLoginIn): Result<TaskSourceDto> = call { it.moodleLoginTaskSource(body) }
    suspend fun syncTaskSource(id: Long): Result<TaskSourceDto> = call { it.syncTaskSource(id) }
    suspend fun createTask(text: String): Result<TaskDto> = call { it.createTask(TaskCreateIn(text = text)) }
    suspend fun previewTask(text: String): Result<TaskPreviewDto> = call { it.parseTask(TaskTextIn(text)) }
    suspend fun createTask(preview: TaskPreviewDto): Result<TaskDto> = call {
        it.createTask(TaskCreateIn(title = preview.title, dueAt = preview.dueAt, label = preview.label))
    }
    suspend fun setDone(id: Long, done: Boolean): Result<TaskDto> = call { it.patchTask(id, TaskPatchIn(done)) }
    suspend fun deleteTask(id: Long): Result<Unit> = call {
        val r = it.deleteTask(id)
        if (!r.isSuccessful) throw HttpException(r)
    }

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
        const val KEY_OPEN = "tasks:open"
        const val KEY_DONE = "tasks:done"
        const val KEY_SOURCES = "task-sources"
        private val TASKS = ListSerializer(TaskDto.serializer())
        private val SOURCES = ListSerializer(TaskSourceDto.serializer())
    }
}
