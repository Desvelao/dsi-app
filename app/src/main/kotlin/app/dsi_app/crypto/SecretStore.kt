package app.dsi_app.crypto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/** Small named secrets (provider tokens). Never logged, never written in clear. */
interface SecretStore {
    fun put(name: String, value: String)
    fun get(name: String): String?
    fun delete(name: String)
}

/** What a provider needs from the account's identity key when the user opts in to signing in CI. */
interface SigningKeys {
    fun hasKey(accountId: String): Boolean

    /** The 32-byte Ed25519 seed. Handing it out is a deliberate, user-visible choice (it goes into a repository secret). */
    fun exportSeed(accountId: String): ByteArray?
}

/** AES-GCM with a key that lives in the Android Keystore; one file per secret in app-private storage. */
@Singleton
class KeystoreSecretStore @Inject constructor(@ApplicationContext private val context: Context) : SecretStore {
    private fun file(name: String) = File(File(context.filesDir, "secrets").apply { mkdirs() }, name.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".bin")

    override fun put(name: String, value: String) {
        val cipher = Cipher.getInstance(AES).apply { init(Cipher.ENCRYPT_MODE, key()) }
        file(name).writeBytesAtomic(cipher.iv + cipher.doFinal(value.toByteArray()))
    }

    /** The secret, or null when it is missing or cannot be decrypted (Keystore alias lost or invalidated, corrupt file). */
    override fun get(name: String): String? {
        val f = file(name).takeIf { it.exists() } ?: return null
        return try {
            val blob = f.readBytes()
            val cipher = Cipher.getInstance(AES).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob, 0, IV_LEN)) }
            String(cipher.doFinal(blob, IV_LEN, blob.size - IV_LEN))
        } catch (e: Exception) {
            null
        }
    }

    override fun delete(name: String) { file(name).delete() }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    }

    private companion object { const val ALIAS = "dsi-secret-wrap"; const val AES = "AES/GCM/NoPadding"; const val IV_LEN = 12 }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SecretsModule {
    @Binds abstract fun secretStore(impl: KeystoreSecretStore): SecretStore
    @Binds abstract fun signingKeys(impl: KeyVault): SigningKeys
}
