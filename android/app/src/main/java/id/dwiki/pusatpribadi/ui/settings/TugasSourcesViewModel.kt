package id.dwiki.pusatpribadi.ui.settings

import androidx.lifecycle.ViewModel
import id.dwiki.pusatpribadi.data.TugasRepository
import id.dwiki.pusatpribadi.data.remote.MoodleLoginIn
import id.dwiki.pusatpribadi.data.remote.TaskSourceIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** The two Moodle sites (spec §17). */
val TUGAS_SITES: Map<String, String> = linkedMapOf(
    "IFLab" to "https://praktikum-iflab.gunadarma.ac.id",
    "V-Class" to "https://v-class.gunadarma.ac.id",
)

data class SiteForm(
    val secret: String = "",
    val username: String = "",
    val password: String = "",
    val manualKey: Boolean = false,
    val useIcal: Boolean = false,
    val saving: Boolean = false,
    val error: String? = null,
    val savedMessage: String? = null,
)

data class TugasSourcesUi(val sites: Map<String, SiteForm> = TUGAS_SITES.keys.associateWith { SiteForm() })

/**
 * Holds pasted keys or one-time login credentials only until sent; after success all input fields
 * are cleared (the server stores only the encrypted Moodle token or iCal URL).
 */
class TugasSourcesViewModel(private val repo: TugasRepository) : ViewModel() {
    private val _ui = MutableStateFlow(TugasSourcesUi())
    val ui: StateFlow<TugasSourcesUi> = _ui.asStateFlow()

    private fun edit(name: String, f: (SiteForm) -> SiteForm) =
        _ui.update { it.copy(sites = it.sites + (name to f(it.sites.getValue(name)))) }

    fun onSecretChange(name: String, value: String) =
        edit(name) { it.copy(secret = value, error = null, savedMessage = null) }

    fun onUsernameChange(name: String, value: String) =
        edit(name) { it.copy(username = value, error = null, savedMessage = null) }

    fun onPasswordChange(name: String, value: String) =
        edit(name) { it.copy(password = value, error = null, savedMessage = null) }

    fun onManualKeyChange(name: String, value: Boolean) =
        edit(name) { it.copy(manualKey = value, error = null, savedMessage = null) }

    fun onUseIcalChange(name: String, value: Boolean) =
        edit(name) { it.copy(useIcal = value, error = null, savedMessage = null) }

    suspend fun save(name: String): Boolean {
        val form = _ui.value.sites.getValue(name)
        val secret = form.secret.trim()
        if (secret.isEmpty()) {
            edit(name) { it.copy(error = "Tempel kuncinya dulu") }
            return false
        }
        edit(name) { it.copy(saving = true, error = null) }
        val body = TaskSourceIn(
            kind = if (form.useIcal) "ical" else "moodle",
            name = name,
            baseUrl = TUGAS_SITES.getValue(name),
            secret = secret,
        )
        val result = repo.saveTaskSource(body)
        return result.fold(
            onSuccess = { src ->
                edit(name) { it.copy(secret = "", saving = false, savedMessage = src.lastError ?: "Tersimpan") }
                true
            },
            onFailure = { e ->
                edit(name) { it.copy(saving = false, error = e.message) }
                false
            },
        )
    }

    /** Token handed back by the site after a Microsoft/Google login (see MoodleSso.kt). */
    suspend fun saveSsoToken(name: String, token: String): Boolean {
        edit(name) { it.copy(saving = true, error = null, savedMessage = null) }
        val body = TaskSourceIn(kind = "moodle", name = name, baseUrl = TUGAS_SITES.getValue(name), secret = token)
        return repo.saveTaskSource(body).fold(
            onSuccess = { src ->
                edit(name) { it.copy(saving = false, savedMessage = src.lastError ?: "Login Microsoft berhasil, tersimpan") }
                true
            },
            onFailure = { e ->
                edit(name) { it.copy(saving = false, error = e.message) }
                false
            },
        )
    }

    suspend fun loginAndSave(name: String): Boolean {
        val form = _ui.value.sites.getValue(name)
        val username = form.username.trim()
        if (username.isEmpty() || form.password.isEmpty()) {
            edit(name) { it.copy(error = "Isi username dan password dulu") }
            return false
        }
        edit(name) { it.copy(saving = true, error = null) }
        val body = MoodleLoginIn(
            name = name,
            baseUrl = TUGAS_SITES.getValue(name),
            username = username,
            password = form.password,
        )
        val result = repo.moodleLoginTaskSource(body)
        return result.fold(
            onSuccess = { src ->
                edit(name) {
                    it.copy(
                        username = "",
                        password = "",
                        secret = "",
                        saving = false,
                        savedMessage = src.lastError ?: "Token diambil & tersimpan",
                    )
                }
                true
            },
            onFailure = { e ->
                edit(name) { it.copy(saving = false, error = e.message) }
                false
            },
        )
    }
}
