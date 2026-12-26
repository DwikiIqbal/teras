package id.dwiki.pusatpribadi.data.settings

class FakeSecretStore(
    private var token: String? = null,
    private var geminiKey: String? = null,
) : SecretStore {
    override suspend fun putToken(token: String) {
        this.token = token
    }

    override suspend fun getToken(): String? = token

    override suspend fun clear() {
        token = null
    }

    override suspend fun putGeminiKey(key: String) {
        this.geminiKey = key
    }

    override suspend fun getGeminiKey(): String? = geminiKey

    override suspend fun clearGeminiKey() {
        geminiKey = null
    }
}
