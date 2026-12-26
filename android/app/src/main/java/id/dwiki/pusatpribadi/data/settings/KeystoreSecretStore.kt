package id.dwiki.pusatpribadi.data.settings

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts the API token with an AES/GCM key that never leaves AndroidKeyStore and keeps
 * only "base64(iv):base64(ciphertext)" in DataStore.
 */
class KeystoreSecretStore(context: Context) : SecretStore {
    private val dataStore = context.applicationContext.pusatDataStore

    override suspend fun putToken(token: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val ct = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        val value = b64(cipher.iv) + ":" + b64(ct)
        dataStore.edit { it[TOKEN_CT] = value }
    }

    override suspend fun getToken(): String? {
        val value = dataStore.data.first()[TOKEN_CT] ?: return null
        return try {
            val (iv, ct) = value.split(":", limit = 2).map { Base64.decode(it, Base64.NO_WRAP) }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        } catch (e: Exception) {
            null // key lost (e.g. app data restored elsewhere): owner re-enters the token
        }
    }

    override suspend fun clear() {
        dataStore.edit { it.remove(TOKEN_CT) }
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private fun b64(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "pp_api_token"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        val TOKEN_CT = stringPreferencesKey("api_token_ct")
    }
}
