package app.dsi_app.core.dsi.publish

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Passphrase-encrypted backup of the Ed25519 seed (PBKDF2-HMAC-SHA256 + AES-256-GCM, JDK primitives only so it runs on the JVM and on
 * Android 8+). Layout: `DSIK` | version 1 | iterations (4, big endian) | salt (16) | iv (12) | ciphertext+tag. The header is authenticated.
 * The text form (`dsikey1:` + base64url) is what the QR code carries.
 */
object KeyBackup {
    private val ITERATION_RANGE = 1_000..10_000_000
    const val DEFAULT_ITERATIONS = 600_000 // OWASP guidance for PBKDF2-HMAC-SHA256
    private const val TEXT_PREFIX = "dsikey1:"
    private val magic = byteArrayOf('D'.code.toByte(), 'S'.code.toByte(), 'I'.code.toByte(), 'K'.code.toByte(), 1)
    private const val HEADER = 5 + 4 + 16 + 12

    fun encrypt(seed: ByteArray, passphrase: CharArray, iterations: Int = DEFAULT_ITERATIONS, random: SecureRandom = SecureRandom()): ByteArray {
        require(iterations in ITERATION_RANGE) { "iterations must be in $ITERATION_RANGE" }
        require(seed.size == 32) { "An Ed25519 seed is 32 bytes" }
        require(passphrase.isNotEmpty()) { "Passphrase required" }
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val header = magic + intBytes(iterations) + salt + iv
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key(passphrase, salt, iterations), GCMParameterSpec(128, iv))
            updateAAD(header)
        }
        return header + cipher.doFinal(seed)
    }

    /** The seed, or null for a wrong passphrase or a corrupted or foreign blob. */
    fun decrypt(blob: ByteArray, passphrase: CharArray): ByteArray? {
        if (blob.size < HEADER + 16 || !blob.copyOfRange(0, 5).contentEquals(magic)) return null
        val iterations = ((blob[5].toInt() and 0xff) shl 24) or ((blob[6].toInt() and 0xff) shl 16) or ((blob[7].toInt() and 0xff) shl 8) or (blob[8].toInt() and 0xff)
        if (iterations !in ITERATION_RANGE) return null
        val salt = blob.copyOfRange(9, 25)
        val iv = blob.copyOfRange(25, 37)
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, key(passphrase, salt, iterations), GCMParameterSpec(128, iv))
                updateAAD(blob.copyOfRange(0, HEADER))
            }.doFinal(blob, HEADER, blob.size - HEADER).takeIf { it.size == 32 }
        } catch (e: Exception) {
            null
        }
    }

    fun toText(blob: ByteArray): String = TEXT_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(blob)

    fun fromText(text: String): ByteArray? {
        val start = text.indexOf(TEXT_PREFIX)
        if (start < 0) return null
        // Tolerate surrounding text (a downloaded page or file): the token ends at the first character outside base64url.
        val token = text.substring(start + TEXT_PREFIX.length).takeWhile { it.isLetterOrDigit() || it == '-' || it == '_' }
        return try { Base64.getUrlDecoder().decode(token) } catch (e: IllegalArgumentException) { null }
    }

    private fun intBytes(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())

    private fun key(passphrase: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(passphrase, salt, iterations, 256)
        try {
            return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}
