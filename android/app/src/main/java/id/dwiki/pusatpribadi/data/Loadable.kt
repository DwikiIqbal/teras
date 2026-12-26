package id.dwiki.pusatpribadi.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import id.dwiki.pusatpribadi.data.remote.ApiErrorBody
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import retrofit2.HttpException
import java.io.IOException

/** Screen data: the last known value (cached or fresh), whether a refresh runs, and the last error. */
data class Loadable<T>(val data: T?, val loading: Boolean, val error: String?) {
    /** Showing an older copy because the refresh failed (offline banner). */
    val stale: Boolean get() = data != null && error != null
}

/** Stores the last good API response per key so screens open instantly and work offline. */
interface JsonCache {
    suspend fun get(key: String): String?
    suspend fun put(key: String, value: String)
}

/** Separate file from settings so clearing the cache never touches the server URL or token. */
val Context.pusatCacheStore: DataStore<Preferences> by preferencesDataStore(name = "pusat_cache")

class DataStoreJsonCache(private val store: DataStore<Preferences>) : JsonCache {
    override suspend fun get(key: String): String? = store.data.first()[stringPreferencesKey("cache_$key")]
    override suspend fun put(key: String, value: String) {
        store.edit { it[stringPreferencesKey("cache_$key")] = value }
    }
}

class MemoryJsonCache : JsonCache {
    private val map = mutableMapOf<String, String>()
    override suspend fun get(key: String): String? = map[key]
    override suspend fun put(key: String, value: String) { map[key] = value }
}

const val NOT_CONFIGURED = "Server belum diatur"
const val UNREACHABLE = "Tidak tersambung ke server"

internal val apiJson = Json { ignoreUnknownKeys = true }

/** Human message for an API failure: the server's `detail` when present. */
fun apiErrorMessage(e: Throwable): String = when (e) {
    is HttpException -> if (e.code() == 401) "Token salah" else {
        val detail = runCatching {
            e.response()?.errorBody()?.string()?.let { apiJson.decodeFromString<ApiErrorBody>(it).detail }
        }.getOrNull()
        detail ?: "Server menolak permintaan (${e.code()})"
    }
    is IOException -> UNREACHABLE
    is NotConfiguredException -> NOT_CONFIGURED
    else -> e.message ?: "Terjadi kesalahan"
}

class NotConfiguredException : Exception(NOT_CONFIGURED)
