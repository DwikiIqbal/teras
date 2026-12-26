package id.dwiki.pusatpribadi.data.settings

class FakeSecretStore(private var token: String? = null) : SecretStore {
    override suspend fun putToken(token: String) {
        this.token = token
    }

    override suspend fun getToken(): String? = token

    override suspend fun clear() {
        token = null
    }
}
