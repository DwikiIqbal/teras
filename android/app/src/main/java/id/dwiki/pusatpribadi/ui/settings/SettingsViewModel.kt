package id.dwiki.pusatpribadi.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.dwiki.pusatpribadi.capture.AllowedApps
import id.dwiki.pusatpribadi.data.remote.PusatApi
import id.dwiki.pusatpribadi.data.settings.SecretStore
import id.dwiki.pusatpribadi.data.settings.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.HttpException

sealed interface Connection {
    data object Unknown : Connection
    data object Checking : Connection
    data class Ok(val version: String) : Connection
    data class Error(val msg: String) : Connection
}

data class AppStatus(val pkg: String, val label: String, val lastSeenEpochMs: Long?)

data class SettingsUi(
    val serverUrl: String = "",
    val hasToken: Boolean = false,
    val listenerGranted: Boolean = false,
    val postNotifGranted: Boolean = true,
    val batteryUnrestricted: Boolean = false,
    val connection: Connection = Connection.Unknown,
    val pending: Int = 0,
    val apps: List<AppStatus> = emptyList(),
    val error: String? = null,
    val loaded: Boolean = false,
) {
    val needsOnboarding: Boolean get() = serverUrl.isBlank() || !hasToken || !listenerGranted
}

const val OFFLINE_LABEL = "Belum tersambung ke server, data tersimpan di HP"

class SettingsViewModel(
    private val settings: SettingsStore,
    private val secrets: SecretStore,
    pendingCount: Flow<Int>,
    private val listenerGranted: () -> Boolean,
    private val apiFactory: (baseUrl: String, token: String) -> PusatApi,
    private val postNotifGranted: () -> Boolean = { true },
    private val batteryUnrestricted: () -> Boolean = { false },
) : ViewModel() {

    private val _ui = MutableStateFlow(
        SettingsUi(
            listenerGranted = listenerGranted(),
            postNotifGranted = postNotifGranted(),
            batteryUnrestricted = batteryUnrestricted(),
        ),
    )
    val ui: StateFlow<SettingsUi> = _ui.asStateFlow()

    init {
        viewModelScope.launch {
            val hasToken = secrets.getToken() != null
            _ui.update { it.copy(hasToken = hasToken || it.hasToken) }
            val seen = combine(AllowedApps.packages.map { pkg -> settings.lastSeen(pkg) }) { it.toList() }
            combine(settings.serverUrl, pendingCount, seen) { url, pending, lastSeen ->
                Triple(url, pending, lastSeen)
            }.collect { (url, pending, lastSeen) ->
                val apps = AllowedApps.packages.mapIndexed { i, pkg ->
                    AppStatus(pkg, AllowedApps.labels[pkg] ?: pkg, lastSeen[i])
                }
                _ui.update { it.copy(serverUrl = url.orEmpty(), pending = pending, apps = apps, loaded = true) }
            }
        }
    }

    /** Validates and stores URL + token. A blank token keeps the one already saved. */
    suspend fun save(url: String, token: String): Boolean {
        val clean = try {
            SettingsStore.normalizeServerUrl(url)
        } catch (e: IllegalArgumentException) {
            _ui.update { it.copy(error = e.message) }
            return false
        }
        if (token.isBlank() && !_ui.value.hasToken) {
            _ui.update { it.copy(error = "Token belum diisi") }
            return false
        }
        settings.setServerUrl(clean)
        if (token.isNotBlank()) secrets.putToken(token.trim())
        _ui.update { it.copy(serverUrl = clean, hasToken = true, error = null, connection = Connection.Unknown) }
        return true
    }

    suspend fun testConnection() {
        val url = settings.serverUrl.first()
        val token = secrets.getToken()
        if (url == null || token == null) {
            _ui.update { it.copy(connection = Connection.Error("Alamat server dan token belum diisi")) }
            return
        }
        _ui.update { it.copy(connection = Connection.Checking) }
        val result = try {
            Connection.Ok(apiFactory(url, token).health().version)
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            if (e.code() == 401) Connection.Error("Token salah") else Connection.Error("Server menjawab ${e.code()}")
        } catch (e: Exception) {
            Connection.Error(OFFLINE_LABEL)
        }
        _ui.update { it.copy(connection = result) }
    }

    fun refreshListenerState() {
        _ui.update {
            it.copy(
                listenerGranted = listenerGranted(),
                postNotifGranted = postNotifGranted(),
                batteryUnrestricted = batteryUnrestricted(),
            )
        }
    }

    fun clearError() {
        _ui.update { it.copy(error = null) }
    }
}
