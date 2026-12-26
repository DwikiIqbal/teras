package id.dwiki.pusatpribadi.data.settings

/** Holds sensitive API credentials; implementations must keep them encrypted at rest. */
interface SecretStore {
    suspend fun putToken(token: String)
    suspend fun getToken(): String?
    suspend fun clear()

    /** Optional user-supplied Gemini API key for on-device Agent in Standalone Mode (BYOK). */
    suspend fun putGeminiKey(key: String) {}
    suspend fun getGeminiKey(): String? = null
    suspend fun clearGeminiKey() {}

    /** Optional VNC WebSocket token for direct Remote Desktop Laptop without a server. */
    suspend fun putRemoteToken(token: String) {}
    suspend fun getRemoteToken(): String? = null
    suspend fun clearRemoteToken() {}
}
