package id.dwiki.pusatpribadi.data.settings

/** Holds the server API token; implementations must keep it encrypted at rest. */
interface SecretStore {
    suspend fun putToken(token: String)
    suspend fun getToken(): String?
    suspend fun clear()
}
