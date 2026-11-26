package app.dsi_app.crypto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import app.dsi_app.core.dsi.Ed25519
import app.dsi_app.core.dsi.Ed25519Keys
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/** Ed25519 verification on Android (the platform only gained EdDSA in API 33), via BouncyCastle. */
@Singleton
class BcEd25519 @Inject constructor() : Ed25519 {
    override fun verify(publicKeyB64: String, message: ByteArray, signature: ByteArray): Boolean {
        val raw = Ed25519Keys.rawFromB64(publicKeyB64) ?: return false
        val signer = Ed25519Signer().apply { init(false, Ed25519PublicKeyParameters(raw, 0)); update(message, 0, message.size) }
        return signer.verifySignature(signature)
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class CryptoModule {
    @Binds abstract fun ed25519(impl: BcEd25519): Ed25519
}

/**
 * Private keys never leave encrypted storage: the 32-byte seed is sealed with an AES-GCM key that lives in the
 * Android Keystore and written to app-private storage, one file per account.
 */
@Singleton
class KeyVault @Inject constructor(@ApplicationContext private val context: Context) : SigningKeys {
    private fun file(accountId: String) = File(File(context.filesDir, "keys").apply { mkdirs() }, "$accountId.key")

    override fun hasKey(accountId: String) = file(accountId).exists()

    /** Creates a new key pair for the account and returns the public key as SPKI base64 for the vCard. */
    fun generate(accountId: String): String {
        val pair = Ed25519KeyPairGenerator().apply { init(Ed25519KeyGenerationParameters(SecureRandom())) }.generateKeyPair()
        val seed = (pair.private as Ed25519PrivateKeyParameters).encoded
        val cipher = Cipher.getInstance(AES).apply { init(Cipher.ENCRYPT_MODE, wrapKey()) }
        file(accountId).writeBytesAtomic(cipher.iv + cipher.doFinal(seed))
        seed.fill(0)
        return Ed25519Keys.spkiB64((pair.public as Ed25519PublicKeyParameters).encoded)
    }

    fun sign(accountId: String, message: ByteArray): ByteArray {
        val seed = readSeed(accountId) ?: error("The identity key on this device cannot be read")
        try {
            return Ed25519Signer().apply { init(true, Ed25519PrivateKeyParameters(seed, 0)); update(message, 0, message.size) }.generateSignature()
        } finally {
            seed.fill(0)
        }
    }

    /** Stores a restored seed (sealed like a generated one, replacing any existing key) and returns its public key as SPKI base64. */
    fun importSeed(accountId: String, seed: ByteArray): String {
        require(seed.size == 32) { "An Ed25519 seed is 32 bytes" }
        val cipher = Cipher.getInstance(AES).apply { init(Cipher.ENCRYPT_MODE, wrapKey()) }
        file(accountId).writeBytesAtomic(cipher.iv + cipher.doFinal(seed))
        return Ed25519Keys.spkiB64(Ed25519PrivateKeyParameters(seed, 0).generatePublicKey().encoded)
    }

    /** The seed, or null when there is no key or it cannot be decrypted (Keystore alias lost or invalidated, corrupt file). */
    override fun exportSeed(accountId: String): ByteArray? = readSeed(accountId)

    /** True when a key file exists and can actually be decrypted on this device; [hasKey] only checks the file. */
    fun isUsable(accountId: String): Boolean = readSeed(accountId)?.also { it.fill(0) } != null

    private fun readSeed(accountId: String): ByteArray? {
        val f = file(accountId).takeIf { it.exists() } ?: return null
        return try {
            val blob = f.readBytes()
            val cipher = Cipher.getInstance(AES).apply { init(Cipher.DECRYPT_MODE, wrapKey(), GCMParameterSpec(128, blob, 0, IV_LEN)) }
            cipher.doFinal(blob, IV_LEN, blob.size - IV_LEN).takeIf { it.size == 32 }
        } catch (e: Exception) {
            null
        }
    }

    /** Public key (SPKI base64) of the stored seed, or null when there is no key. */
    fun publicKey(accountId: String): String? {
        val seed = exportSeed(accountId) ?: return null
        try {
            return Ed25519Keys.spkiB64(Ed25519PrivateKeyParameters(seed, 0).generatePublicKey().encoded)
        } finally { seed.fill(0) }
    }

    fun delete(accountId: String) { file(accountId).delete() }

    private fun wrapKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
        }.generateKey()
    }

    private companion object {
        const val ALIAS = "dsi-key-wrap"
        const val AES = "AES/GCM/NoPadding"
        const val IV_LEN = 12
    }
}
